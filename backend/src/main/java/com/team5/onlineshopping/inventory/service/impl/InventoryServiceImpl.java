package com.team5.onlineshopping.inventory.service.impl;

import com.team5.onlineshopping.common.enums.ReservationStatus;
import com.team5.onlineshopping.common.exception.BadRequestException;
import com.team5.onlineshopping.common.exception.ResourceNotFoundException;
import com.team5.onlineshopping.inventory.dto.ReservationItem;
import com.team5.onlineshopping.inventory.dto.StockAvailabilityResponse;
import com.team5.onlineshopping.inventory.dto.StockReservationRequest;
import com.team5.onlineshopping.inventory.dto.StockReservationResult;
import com.team5.onlineshopping.inventory.dto.StockRestorationRequest;
import com.team5.onlineshopping.inventory.entity.StockReservation;
import com.team5.onlineshopping.inventory.entity.StockReservationItem;
import com.team5.onlineshopping.inventory.repository.StockReservationItemRepository;
import com.team5.onlineshopping.inventory.repository.StockReservationRepository;
import com.team5.onlineshopping.inventory.service.InventoryService;
import com.team5.onlineshopping.product.entity.Product;
import com.team5.onlineshopping.product.repository.ProductRepository;
import com.team5.onlineshopping.user.entity.User;
import com.team5.onlineshopping.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Production implementation of the InventoryService contract.
 * <p>
 * Key Invariants:
 * - Atomic multi-product reservation: locks Product rows in ascending ID order with PESSIMISTIC_WRITE.
 * - Fixed 15-minute reservation TTL enforced by this service; caller-supplied expiresAt is silently ignored.
 * - Underflows are strictly detected and rejected (no Math.max masking), triggering transaction rollback.
 * - When confirmReservation encounters an expired reservation, expiry transition and stock return are committed
 *   in the locked transaction before the caller receives BadRequestException (avoiding REQUIRES_NEW self-deadlock).
 * - Concurrent execution of confirmReservation, releaseReservation, and expireStaleReservations locks reservations
 *   with PESSIMISTIC_WRITE to prevent duplicate stock updates.
 */
@Service
public class InventoryServiceImpl implements InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryServiceImpl.class);

    private final ProductRepository productRepository;
    private final StockReservationRepository stockReservationRepository;
    private final StockReservationItemRepository stockReservationItemRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;
    private final PlatformTransactionManager transactionManager;

    @Autowired
    public InventoryServiceImpl(ProductRepository productRepository,
                                StockReservationRepository stockReservationRepository,
                                StockReservationItemRepository stockReservationItemRepository,
                                UserRepository userRepository,
                                EntityManager entityManager,
                                PlatformTransactionManager transactionManager) {
        this.productRepository = productRepository;
        this.stockReservationRepository = stockReservationRepository;
        this.stockReservationItemRepository = stockReservationItemRepository;
        this.userRepository = userRepository;
        this.entityManager = entityManager;
        this.transactionManager = transactionManager;
    }

    @Override
    @Transactional(readOnly = true)
    public StockAvailabilityResponse checkAvailability(Long productId, int quantity) {
        if (productId == null) {
            throw new BadRequestException("Product ID cannot be null");
        }
        if (quantity <= 0) {
            throw new BadRequestException("Quantity must be greater than zero");
        }

        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + productId));

        boolean purchasable = product.isActive() && product.getAvailableStock() >= quantity;
        return new StockAvailabilityResponse(productId, product.getAvailableStock(), product.getReservedStock(), purchasable);
    }

    @Override
    @Transactional
    public StockReservationResult reserveStock(StockReservationRequest request) {
        if (request == null) {
            throw new BadRequestException("Stock reservation request cannot be null");
        }
        if (request.getCheckoutReference() == null || request.getCheckoutReference().isBlank()) {
            throw new BadRequestException("Checkout reference is required");
        }
        if (request.getCustomerId() == null) {
            throw new BadRequestException("Customer ID is required");
        }
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new BadRequestException("Reservation request must contain at least one item");
        }

        // Architecture contract: fixed 15-minute reservation TTL — caller-supplied expiresAt is ignored.
        Instant effectiveExpiry = Instant.now().plus(15, ChronoUnit.MINUTES);

        String checkoutRef = request.getCheckoutReference().trim();

        // Idempotency check: return existing reservation if already created for this checkoutReference
        Optional<StockReservation> existing = stockReservationRepository.findByCheckoutReference(checkoutRef);
        if (existing.isPresent()) {
            StockReservation res = existing.get();
            if (res.getStatus() == ReservationStatus.ACTIVE) {
                if (res.getExpiresAt().isAfter(Instant.now())) {
                    return mapToResult(res);
                }
                throw new BadRequestException("Stock reservation for checkout reference '" + checkoutRef
                        + "' has expired at: " + res.getExpiresAt());
            } else if (res.getStatus() == ReservationStatus.COMMITTED) {
                return mapToResult(res);
            } else {
                throw new BadRequestException("Stock reservation for checkout reference '" + checkoutRef
                        + "' already exists in terminal status: " + res.getStatus());
            }
        }

        User customer = userRepository.findById(request.getCustomerId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found with id: " + request.getCustomerId()));

        // Validate every item and productId before sorting to avoid NullPointerException
        for (ReservationItem item : request.getItems()) {
            if (item == null) {
                throw new BadRequestException("Reservation item cannot be null");
            }
            if (item.getProductId() == null) {
                throw new BadRequestException("Product ID cannot be null in reservation item");
            }
            if (item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new BadRequestException("Quantity must be greater than zero for product id: " + item.getProductId());
            }
        }

        // Invariant: Sort items in ascending Product ID order to prevent database deadlocks under concurrency
        List<ReservationItem> sortedItems = request.getItems().stream()
                .sorted(Comparator.comparing(ReservationItem::getProductId))
                .toList();

        // Lock all product rows in ascending order and validate sufficient available stock atomically
        List<Product> lockedProducts = new ArrayList<>();
        for (ReservationItem item : sortedItems) {
            // Pessimistic write lock: SELECT ... FOR UPDATE
            Product product = entityManager.find(Product.class, item.getProductId(), LockModeType.PESSIMISTIC_WRITE);
            if (product == null) {
                throw new ResourceNotFoundException("Product not found with id: " + item.getProductId());
            }

            if (!product.isActive()) {
                throw new BadRequestException("Product is not active: " + product.getName());
            }

            // Strict underflow prevention: fail entire atomic transaction if any item has insufficient stock
            if (product.getAvailableStock() < item.getQuantity()) {
                throw new BadRequestException("Insufficient available stock for product: " + product.getName()
                        + ". Available: " + product.getAvailableStock() + ", requested: " + item.getQuantity());
            }

            lockedProducts.add(product);
        }

        // Generate collision-safe reservation code
        String reservationCode = "RES-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
        StockReservation reservation = new StockReservation(reservationCode, customer, checkoutRef);

        reservation.setExpiresAt(effectiveExpiry);

        // Apply atomic stock arithmetic: decrement availableStock, increment reservedStock
        for (int i = 0; i < sortedItems.size(); i++) {
            ReservationItem item = sortedItems.get(i);
            Product product = lockedProducts.get(i);

            int newAvailable = product.getAvailableStock() - item.getQuantity();
            if (newAvailable < 0) {
                throw new IllegalStateException("Stock underflow detected for product " + product.getId());
            }

            product.setAvailableStock(newAvailable);
            product.setReservedStock(product.getReservedStock() + item.getQuantity());
            productRepository.save(product);

            StockReservationItem resItem = new StockReservationItem(reservation, product, item.getQuantity());
            reservation.addItem(resItem);
        }

        // Persist reservation; any DataIntegrityViolationException propagates and rolls back the transaction.
        // Duplicate checkoutReference collisions are prevented by the idempotency check above.
        StockReservation saved = stockReservationRepository.save(reservation);
        return mapToResult(saved);
    }

    @Override
    public void confirmReservation(String checkoutReference) {
        if (checkoutReference == null || checkoutReference.isBlank()) {
            throw new BadRequestException("Checkout reference cannot be null or blank");
        }

        String checkoutRef = checkoutReference.trim();
        // Use PROPAGATION_REQUIRED via TransactionTemplate so that:
        // 1. The StockReservation row lock (PESSIMISTIC_WRITE) and expiry stock restoration happen in one transaction
        //    with no self-deadlock (unlike spawning REQUIRES_NEW while holding the same row lock).
        // 2. When standalone, the transaction commits before BadRequestException is thrown for an expired reservation.
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);

        Instant expiredAt = txTemplate.execute(status -> {
            StockReservation reservation = stockReservationRepository.findByCheckoutReferenceForUpdate(checkoutRef)
                    .orElseThrow(() -> new ResourceNotFoundException("Stock reservation not found for checkoutReference: " + checkoutRef));

            // Idempotency: if already COMMITTED, return successfully
            if (reservation.getStatus() == ReservationStatus.COMMITTED) {
                return null;
            }

            if (reservation.getStatus() != ReservationStatus.ACTIVE) {
                throw new BadRequestException("Cannot confirm stock reservation in status: " + reservation.getStatus());
            }

            // Check TTL expiration: expire and restore stock in the same locked transaction,
            // then throw BadRequestException after this transaction completes.
            if (reservation.getExpiresAt().isBefore(Instant.now())) {
                expireLockedReservationAndRestoreStock(reservation);
                return reservation.getExpiresAt();
            }

            // Sort items in ascending product ID order for consistent locking
            List<StockReservationItem> sortedItems = reservation.getItems().stream()
                    .sorted(Comparator.comparing(item -> item.getProduct().getId()))
                    .toList();

            // Lock and validate all products before mutating status or stock (prevents partial updates)
            List<Product> lockedProducts = new ArrayList<>();
            for (StockReservationItem item : sortedItems) {
                Long productId = item.getProduct().getId();
                Product product = entityManager.find(Product.class, productId, LockModeType.PESSIMISTIC_WRITE);
                if (product == null) {
                    throw new ResourceNotFoundException("Product not found with id: " + productId);
                }
                if (product.getReservedStock() < item.getQuantity()) {
                    throw new IllegalStateException("Stock underflow detected: reserved stock for product "
                            + product.getId() + " is " + product.getReservedStock() + ", attempted decrement: " + item.getQuantity());
                }
                lockedProducts.add(product);
            }

            // Payment captured: commit reservation (reserved stock permanently decremented)
            reservation.setStatus(ReservationStatus.COMMITTED);
            for (int i = 0; i < sortedItems.size(); i++) {
                Product product = lockedProducts.get(i);
                product.setReservedStock(product.getReservedStock() - sortedItems.get(i).getQuantity());
                productRepository.save(product);
            }
            stockReservationRepository.save(reservation);
            return null;
        });

        if (expiredAt != null) {
            throw new BadRequestException("Stock reservation for checkoutReference '" + checkoutRef
                    + "' has expired at: " + expiredAt);
        }
    }

    @Override
    @Transactional
    public void releaseReservation(String checkoutReference) {
        if (checkoutReference == null || checkoutReference.isBlank()) {
            throw new BadRequestException("Checkout reference cannot be null or blank");
        }

        String checkoutRef = checkoutReference.trim();
        StockReservation reservation = stockReservationRepository.findByCheckoutReferenceForUpdate(checkoutRef)
                .orElseThrow(() -> new ResourceNotFoundException("Stock reservation not found for checkoutReference: " + checkoutRef));

        // Idempotency: if already RELEASED or EXPIRED, stock has already been returned
        if (reservation.getStatus() == ReservationStatus.RELEASED || reservation.getStatus() == ReservationStatus.EXPIRED) {
            return;
        }

        if (reservation.getStatus() == ReservationStatus.COMMITTED) {
            throw new BadRequestException("Cannot release already committed stock reservation for checkout reference: " + checkoutRef);
        }

        List<StockReservationItem> sortedItems = reservation.getItems().stream()
                .sorted(Comparator.comparing(item -> item.getProduct().getId()))
                .toList();

        // Lock and validate all products before mutating status or restoring stock (prevents partial updates)
        List<Product> lockedProducts = new ArrayList<>();
        for (StockReservationItem item : sortedItems) {
            Long productId = item.getProduct().getId();
            Product product = entityManager.find(Product.class, productId, LockModeType.PESSIMISTIC_WRITE);
            if (product == null) {
                throw new ResourceNotFoundException("Product not found with id: " + productId);
            }
            if (product.getReservedStock() < item.getQuantity()) {
                throw new IllegalStateException("Stock underflow detected: reserved stock for product "
                        + product.getId() + " is " + product.getReservedStock() + ", attempted decrement: " + item.getQuantity());
            }
            lockedProducts.add(product);
        }

        // Active reservation cancelled/failed: return reserved stock to available pool
        reservation.setStatus(ReservationStatus.RELEASED);
        for (int i = 0; i < sortedItems.size(); i++) {
            Product product = lockedProducts.get(i);
            int quantity = sortedItems.get(i).getQuantity();
            product.setReservedStock(product.getReservedStock() - quantity);
            product.setAvailableStock(product.getAvailableStock() + quantity);
            productRepository.save(product);
        }
        stockReservationRepository.save(reservation);
    }

    @Override
    @Transactional
    public void restoreCommittedStock(StockRestorationRequest request) {
        if (request == null) {
            throw new BadRequestException("Stock restoration request cannot be null");
        }
        if (request.getProductId() == null) {
            throw new BadRequestException("Product ID is required for stock restoration");
        }
        if (request.getQuantity() == null || request.getQuantity() <= 0) {
            throw new BadRequestException("Restoration quantity must be greater than zero");
        }

        Product product = entityManager.find(Product.class, request.getProductId(), LockModeType.PESSIMISTIC_WRITE);
        if (product == null) {
            throw new ResourceNotFoundException("Product not found with id: " + request.getProductId());
        }

        // Restore committed stock directly back to availableStock
        product.setAvailableStock(product.getAvailableStock() + request.getQuantity());
        productRepository.save(product);
    }

    @Override
    public void expireStaleReservations() {
        List<Long> staleReservationIds =
                stockReservationRepository.findIdsByStatusAndExpiresAtBefore(ReservationStatus.ACTIVE, Instant.now());

        if (staleReservationIds.isEmpty()) {
            return;
        }

        // Separate template using PROPAGATION_REQUIRES_NEW so each reservation expires in its own
        // independent transaction and fresh persistence context (leaves confirmReservation's REQUIRED template untouched).
        TransactionTemplate requiresNewTx = new TransactionTemplate(transactionManager);
        requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        for (Long reservationId : staleReservationIds) {
            try {
                requiresNewTx.executeWithoutResult(status -> expireReservationAndRestoreStock(reservationId));
            } catch (RuntimeException ex) {
                // Roll back only the failing reservation and continue expiring the remaining batch
                log.error("Failed to expire stale stock reservation id={}: {}", reservationId, ex.getMessage(), ex);
            }
        }
    }

    /**
     * Atomically expires a single reservation, locks its products in ascending ID order,
     * and returns the reserved stock to the available pool.
     * <p>
     * Re-checks ACTIVE status under PESSIMISTIC_WRITE lock to prevent double stock restoration under concurrency.
     */
    private void expireReservationAndRestoreStock(Long reservationId) {
        StockReservation res = entityManager.find(StockReservation.class, reservationId, LockModeType.PESSIMISTIC_WRITE);
        Instant now = Instant.now();
        if (res == null
                || res.getStatus() != ReservationStatus.ACTIVE
                || res.getExpiresAt() == null
                || !res.getExpiresAt().isBefore(now)) {
            // Guard against concurrent status changes or extended/missing expiry time
            return;
        }
        expireLockedReservationAndRestoreStock(res);
    }

    private void expireLockedReservationAndRestoreStock(StockReservation res) {
        List<StockReservationItem> sorted = res.getItems().stream()
                .sorted(Comparator.comparing(item -> item.getProduct().getId()))
                .toList();

        // Lock and validate all products before mutating status or restoring stock (prevents partial updates)
        List<Product> lockedProducts = new ArrayList<>();
        for (StockReservationItem item : sorted) {
            Long productId = item.getProduct().getId();
            Product product = entityManager.find(Product.class, productId, LockModeType.PESSIMISTIC_WRITE);
            if (product == null) {
                throw new ResourceNotFoundException("Product not found with id: " + productId);
            }
            if (product.getReservedStock() < item.getQuantity()) {
                throw new IllegalStateException("Stock underflow detected: reserved stock for product "
                        + product.getId() + " is " + product.getReservedStock() + ", required: " + item.getQuantity());
            }
            lockedProducts.add(product);
        }

        res.setStatus(ReservationStatus.EXPIRED);
        for (int i = 0; i < sorted.size(); i++) {
            Product product = lockedProducts.get(i);
            int quantity = sorted.get(i).getQuantity();
            product.setReservedStock(product.getReservedStock() - quantity);
            product.setAvailableStock(product.getAvailableStock() + quantity);
            productRepository.save(product);
        }
        stockReservationRepository.save(res);
    }

    private StockReservationResult mapToResult(StockReservation reservation) {
        List<ReservationItem> items = reservation.getItems() != null
                ? reservation.getItems().stream()
                .map(i -> new ReservationItem(i.getProduct().getId(), i.getQuantity()))
                .toList()
                : List.of();

        return new StockReservationResult(
                reservation.getCheckoutReference(),
                reservation.getReservationCode(),
                reservation.getStatus(),
                items,
                reservation.getExpiresAt()
        );
    }
}
