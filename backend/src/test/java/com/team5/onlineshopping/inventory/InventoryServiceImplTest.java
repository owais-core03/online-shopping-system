package com.team5.onlineshopping.inventory;

import com.team5.onlineshopping.common.enums.ReservationStatus;
import com.team5.onlineshopping.common.enums.Role;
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
import com.team5.onlineshopping.inventory.service.impl.InventoryServiceImpl;
import com.team5.onlineshopping.product.entity.Product;
import com.team5.onlineshopping.product.repository.ProductRepository;
import com.team5.onlineshopping.user.entity.User;
import com.team5.onlineshopping.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Isolated Mockito unit tests for InventoryServiceImpl logic.
 * <p>
 * Note: These are mocked service-level unit tests. Real database-level concurrency and
 * constraint verification are validated via Spring Boot database integration tests.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("InventoryServiceImpl Mocked Unit Tests")
class InventoryServiceImplTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private StockReservationRepository stockReservationRepository;

    @Mock
    private StockReservationItemRepository stockReservationItemRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private EntityManager entityManager;

    @Mock
    private PlatformTransactionManager transactionManager;

    @InjectMocks
    private InventoryServiceImpl inventoryService;

    private User seller;
    private User customer;
    private Product product1;
    private Product product2;

    @BeforeEach
    void setUp() {
        seller = new User("seller@shop.com", "hash", "Tech Store", "1234567890", Role.SELLER);
        seller.setId(10L);

        customer = new User("cust@shop.com", "hash", "Alice", "0987654321", Role.CUSTOMER);
        customer.setId(20L);

        product1 = new Product(seller, "Mouse", "Logitech", "Accessories", "Wireless mouse", "{}", new BigDecimal("25.00"), 50);
        product1.setId(101L);

        product2 = new Product(seller, "Keyboard", "Keychron", "Accessories", "Mechanical keyboard", "{}", new BigDecimal("80.00"), 20);
        product2.setId(102L);
    }

    // ==================== 1. Check Availability Tests ====================

    @Test
    @DisplayName("checkAvailability returns purchasable true when available stock is sufficient and product is active")
    void checkAvailability_sufficientStock_returnsTrue() {
        when(productRepository.findById(101L)).thenReturn(Optional.of(product1));

        StockAvailabilityResponse response = inventoryService.checkAvailability(101L, 10);

        assertThat(response.getProductId()).isEqualTo(101L);
        assertThat(response.getAvailableStock()).isEqualTo(50);
        assertThat(response.getReservedStock()).isEqualTo(0);
        assertThat(response.isPurchasable()).isTrue();
    }

    @Test
    @DisplayName("checkAvailability returns purchasable false when available stock is insufficient")
    void checkAvailability_insufficientStock_returnsFalse() {
        when(productRepository.findById(101L)).thenReturn(Optional.of(product1));

        StockAvailabilityResponse response = inventoryService.checkAvailability(101L, 100);

        assertThat(response.isPurchasable()).isFalse();
    }

    @Test
    @DisplayName("checkAvailability returns purchasable false when product is inactive")
    void checkAvailability_inactiveProduct_returnsFalse() {
        product1.setActive(false);
        when(productRepository.findById(101L)).thenReturn(Optional.of(product1));

        StockAvailabilityResponse response = inventoryService.checkAvailability(101L, 5);

        assertThat(response.isPurchasable()).isFalse();
    }

    // ==================== 2. Reserve Stock Tests ====================

    @Test
    @DisplayName("reserveStock successfully reserves stock and updates available/reserved counts")
    void reserveStock_success() {
        StockReservationRequest request = new StockReservationRequest("CHK-001", 20L, List.of(
                new ReservationItem(101L, 5),
                new ReservationItem(102L, 2)
        ));

        when(stockReservationRepository.findByCheckoutReference("CHK-001")).thenReturn(Optional.empty());
        when(userRepository.findById(20L)).thenReturn(Optional.of(customer));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);
        when(entityManager.find(Product.class, 102L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product2);
        when(stockReservationRepository.save(any(StockReservation.class))).thenAnswer(invocation -> invocation.getArgument(0));

        StockReservationResult result = inventoryService.reserveStock(request);

        assertThat(result.getCheckoutReference()).isEqualTo("CHK-001");
        assertThat(result.getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(result.getReservationCode()).startsWith("RES-");
        assertThat(result.getReservedItems()).hasSize(2);

        // Stock arithmetic check
        assertThat(product1.getAvailableStock()).isEqualTo(45);
        assertThat(product1.getReservedStock()).isEqualTo(5);
        assertThat(product2.getAvailableStock()).isEqualTo(18);
        assertThat(product2.getReservedStock()).isEqualTo(2);

        verify(productRepository).save(product1);
        verify(productRepository).save(product2);
        verify(stockReservationRepository).save(any(StockReservation.class));
    }

    @Test
    @DisplayName("reserveStock acquires locks in ascending Product ID order to eliminate deadlocks")
    void reserveStock_locksInAscendingProductIdOrder() {
        // Provide items in descending order
        StockReservationRequest request = new StockReservationRequest("CHK-ORDER-TEST", 20L, List.of(
                new ReservationItem(102L, 2),
                new ReservationItem(101L, 5)
        ));

        when(stockReservationRepository.findByCheckoutReference("CHK-ORDER-TEST")).thenReturn(Optional.empty());
        when(userRepository.findById(20L)).thenReturn(Optional.of(customer));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);
        when(entityManager.find(Product.class, 102L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product2);
        when(stockReservationRepository.save(any(StockReservation.class))).thenAnswer(inv -> inv.getArgument(0));

        inventoryService.reserveStock(request);

        // Verify lock order was 101 first, then 102
        InOrder inOrder = inOrder(entityManager);
        inOrder.verify(entityManager).find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE);
        inOrder.verify(entityManager).find(Product.class, 102L, LockModeType.PESSIMISTIC_WRITE);
    }

    @Test
    @DisplayName("reserveStock fails atomically when any product has insufficient stock without modifying earlier products")
    void reserveStock_insufficientStock_failsAtomically() {
        StockReservationRequest request = new StockReservationRequest("CHK-FAIL", 20L, List.of(
                new ReservationItem(101L, 5),
                new ReservationItem(102L, 999) // Insufficient
        ));

        when(stockReservationRepository.findByCheckoutReference("CHK-FAIL")).thenReturn(Optional.empty());
        when(userRepository.findById(20L)).thenReturn(Optional.of(customer));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);
        when(entityManager.find(Product.class, 102L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product2);

        assertThatThrownBy(() -> inventoryService.reserveStock(request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Insufficient available stock for product: Keyboard");

        // Verify no changes were committed to product 1
        assertThat(product1.getAvailableStock()).isEqualTo(50);
        assertThat(product1.getReservedStock()).isEqualTo(0);
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
    }

    @Test
    @DisplayName("reserveStock with duplicate checkoutReference returns existing active reservation idempotently")
    void reserveStock_idempotentActive_returnsExisting() {
        StockReservation existingReservation = new StockReservation("RES-EXISTING-123", customer, "CHK-DUP");
        existingReservation.setExpiresAt(Instant.now().plus(10, ChronoUnit.MINUTES));
        existingReservation.addItem(new StockReservationItem(existingReservation, product1, 3));

        when(stockReservationRepository.findByCheckoutReference("CHK-DUP")).thenReturn(Optional.of(existingReservation));

        StockReservationRequest request = new StockReservationRequest("CHK-DUP", 20L, List.of(
                new ReservationItem(101L, 3)
        ));

        StockReservationResult result = inventoryService.reserveStock(request);

        assertThat(result.getReservationCode()).isEqualTo("RES-EXISTING-123");
        assertThat(result.getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        verify(productRepository, never()).save(any());
    }

    @Test
    @DisplayName("reserveStock with expired ACTIVE reservation throws BadRequestException without calling ACTIVE terminal")
    void reserveStock_expiredActiveReservation_throwsExpiredBadRequest() {
        StockReservation expiredActive = new StockReservation("RES-EXPIRED-ACTIVE", customer, "CHK-EXP-ACT");
        expiredActive.setStatus(ReservationStatus.ACTIVE);
        expiredActive.setExpiresAt(Instant.now().minus(5, ChronoUnit.MINUTES));

        when(stockReservationRepository.findByCheckoutReference("CHK-EXP-ACT")).thenReturn(Optional.of(expiredActive));

        StockReservationRequest request = new StockReservationRequest("CHK-EXP-ACT", 20L, List.of(
                new ReservationItem(101L, 2)
        ));

        assertThatThrownBy(() -> inventoryService.reserveStock(request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("has expired")
                .hasMessageNotContaining("terminal status");

        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
    }

    @Test
    @DisplayName("reserveStock rejects null reservation item with BadRequestException before sorting")
    void reserveStock_nullReservationItem_throwsBadRequest() {
        StockReservationRequest request = new StockReservationRequest(
                "CHK-NULL-ITEM",
                20L,
                Arrays.asList(new ReservationItem(101L, 2), null)
        );

        when(stockReservationRepository.findByCheckoutReference("CHK-NULL-ITEM")).thenReturn(Optional.empty());
        when(userRepository.findById(20L)).thenReturn(Optional.of(customer));

        assertThatThrownBy(() -> inventoryService.reserveStock(request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Reservation item cannot be null");

        verify(entityManager, never()).find(eq(Product.class), any(), any(LockModeType.class));
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
    }

    @Test
    @DisplayName("reserveStock rejects reservation item with null productId with BadRequestException before sorting")
    void reserveStock_nullProductId_throwsBadRequest() {
        StockReservationRequest request = new StockReservationRequest(
                "CHK-NULL-PROD",
                20L,
                List.of(new ReservationItem(102L, 2), new ReservationItem(null, 1))
        );

        when(stockReservationRepository.findByCheckoutReference("CHK-NULL-PROD")).thenReturn(Optional.empty());
        when(userRepository.findById(20L)).thenReturn(Optional.of(customer));

        assertThatThrownBy(() -> inventoryService.reserveStock(request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Product ID cannot be null in reservation item");

        verify(entityManager, never()).find(eq(Product.class), any(), any(LockModeType.class));
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
    }

    @Test
    @DisplayName("reserveStock always applies fixed 15-minute TTL regardless of caller-supplied expiresAt override")
    void reserveStock_callerExpiresAtIgnored_fixedTtlApplied() {
        // Caller supplies 60-minute override — must be silently ignored; fixed 15m TTL is applied
        StockReservationRequest request = new StockReservationRequest("CHK-TTL-OVERRIDE", 20L, List.of(
                new ReservationItem(101L, 5)
        ));
        request.setExpiresAt(Instant.now().plus(60, ChronoUnit.MINUTES));

        when(stockReservationRepository.findByCheckoutReference("CHK-TTL-OVERRIDE")).thenReturn(Optional.empty());
        when(userRepository.findById(20L)).thenReturn(Optional.of(customer));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);
        when(stockReservationRepository.save(any(StockReservation.class))).thenAnswer(inv -> inv.getArgument(0));

        Instant before = Instant.now();
        StockReservationResult result = inventoryService.reserveStock(request);
        Instant after = Instant.now();

        // expiresAt must be within [before+15m, after+15m] — the fixed TTL window
        assertThat(result.getExpiresAt()).isAfterOrEqualTo(before.plus(15, ChronoUnit.MINUTES));
        assertThat(result.getExpiresAt()).isBeforeOrEqualTo(after.plus(15, ChronoUnit.MINUTES));
        verify(stockReservationRepository).save(any(StockReservation.class));
    }

    @Test
    @DisplayName("reserveStock always applies fixed 15-minute TTL even when caller supplies a past expiresAt")
    void reserveStock_pastCallerExpiresAtIgnored_fixedTtlApplied() {
        // Caller supplies past expiry — must be silently ignored; fixed 15m TTL is applied
        StockReservationRequest request = new StockReservationRequest("CHK-TTL-PAST", 20L, List.of(
                new ReservationItem(101L, 3)
        ));
        request.setExpiresAt(Instant.now().minus(5, ChronoUnit.MINUTES));

        when(stockReservationRepository.findByCheckoutReference("CHK-TTL-PAST")).thenReturn(Optional.empty());
        when(userRepository.findById(20L)).thenReturn(Optional.of(customer));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);
        when(stockReservationRepository.save(any(StockReservation.class))).thenAnswer(inv -> inv.getArgument(0));

        Instant before = Instant.now();
        StockReservationResult result = inventoryService.reserveStock(request);
        Instant after = Instant.now();

        assertThat(result.getExpiresAt()).isAfterOrEqualTo(before.plus(15, ChronoUnit.MINUTES));
        assertThat(result.getExpiresAt()).isBeforeOrEqualTo(after.plus(15, ChronoUnit.MINUTES));
        verify(stockReservationRepository).save(any(StockReservation.class));
    }

    // ==================== 3. Confirm Reservation Tests ====================

    @Test
    @DisplayName("confirmReservation locks reservation, commits it and permanently decrements reserved stock")
    void confirmReservation_success() {
        StockReservation reservation = new StockReservation("RES-001", customer, "CHK-CONFIRM");
        reservation.addItem(new StockReservationItem(reservation, product1, 5));
        product1.setAvailableStock(45);
        product1.setReservedStock(5);

        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-CONFIRM")).thenReturn(Optional.of(reservation));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);

        inventoryService.confirmReservation("CHK-CONFIRM");

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.COMMITTED);
        assertThat(product1.getReservedStock()).isEqualTo(0);
        assertThat(product1.getAvailableStock()).isEqualTo(45);

        verify(stockReservationRepository).findByCheckoutReferenceForUpdate("CHK-CONFIRM");
        verify(stockReservationRepository, never()).findByCheckoutReference(any());
        verify(productRepository).save(product1);
        verify(stockReservationRepository).save(reservation);
    }

    @Test
    @DisplayName("confirmReservation is idempotent when reservation is already COMMITTED")
    void confirmReservation_alreadyCommitted_returnsSilently() {
        StockReservation reservation = new StockReservation("RES-001", customer, "CHK-ALREADY-COMMITTED");
        reservation.setStatus(ReservationStatus.COMMITTED);

        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-ALREADY-COMMITTED")).thenReturn(Optional.of(reservation));

        inventoryService.confirmReservation("CHK-ALREADY-COMMITTED");

        verify(stockReservationRepository).findByCheckoutReferenceForUpdate("CHK-ALREADY-COMMITTED");
        verify(stockReservationRepository, never()).findByCheckoutReference(any());
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
    }

    @Test
    @DisplayName("confirmReservation throws BadRequestException for RELEASED and EXPIRED reservations")
    void confirmReservation_releasedOrExpired_throwsBadRequest() {
        StockReservation released = new StockReservation("RES-REL", customer, "CHK-REL");
        released.setStatus(ReservationStatus.RELEASED);
        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-REL")).thenReturn(Optional.of(released));

        assertThatThrownBy(() -> inventoryService.confirmReservation("CHK-REL"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Cannot confirm stock reservation in status: RELEASED");

        StockReservation expired = new StockReservation("RES-EXP", customer, "CHK-EXP");
        expired.setStatus(ReservationStatus.EXPIRED);
        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-EXP")).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> inventoryService.confirmReservation("CHK-EXP"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Cannot confirm stock reservation in status: EXPIRED");

        verify(stockReservationRepository).findByCheckoutReferenceForUpdate("CHK-REL");
        verify(stockReservationRepository).findByCheckoutReferenceForUpdate("CHK-EXP");
        verify(stockReservationRepository, never()).findByCheckoutReference(any());
        verify(productRepository, never()).save(any());
    }

    @Test
    @DisplayName("confirmReservation on expired reservation expires it, restores stock, commits and throws BadRequestException")
    void confirmReservation_expiredReservation_expiresAndThrows() {
        StockReservation reservation = new StockReservation("RES-001", customer, "CHK-EXPIRED");
        reservation.setId(99L);
        reservation.setExpiresAt(Instant.now().minus(5, ChronoUnit.MINUTES)); // Expired
        reservation.addItem(new StockReservationItem(reservation, product1, 5));
        product1.setAvailableStock(45);
        product1.setReservedStock(5);

        TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);
        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-EXPIRED")).thenReturn(Optional.of(reservation));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);

        assertThatThrownBy(() -> inventoryService.confirmReservation("CHK-EXPIRED"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Stock reservation for checkoutReference 'CHK-EXPIRED' has expired");

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(product1.getReservedStock()).isEqualTo(0);
        assertThat(product1.getAvailableStock()).isEqualTo(50); // Restored
        verify(stockReservationRepository).findByCheckoutReferenceForUpdate("CHK-EXPIRED");
        verify(stockReservationRepository, never()).findByCheckoutReference(any());
        verify(productRepository).save(product1);
        verify(stockReservationRepository).save(reservation);
        ArgumentCaptor<TransactionDefinition> defCaptor = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager).getTransaction(defCaptor.capture());
        assertThat(defCaptor.getValue().getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRED);
        verify(transactionManager).commit(txStatus);
    }

    @Test
    @DisplayName("confirmReservation throws IllegalStateException on stock underflow rather than masking with Math.max")
    void confirmReservation_underflow_throwsIllegalStateException() {
        StockReservation reservation = new StockReservation("RES-001", customer, "CHK-UNDERFLOW");
        reservation.addItem(new StockReservationItem(reservation, product1, 10));
        product1.setReservedStock(3); // Less than item quantity (10) -> corrupt state

        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-UNDERFLOW")).thenReturn(Optional.of(reservation));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);

        assertThatThrownBy(() -> inventoryService.confirmReservation("CHK-UNDERFLOW"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Stock underflow detected");

        verify(stockReservationRepository).findByCheckoutReferenceForUpdate("CHK-UNDERFLOW");
        verify(stockReservationRepository, never()).save(any());
    }

    @Test
    @DisplayName("confirmReservation throws ResourceNotFoundException when a product is missing without partial updates")
    void confirmReservation_missingProduct_throwsAndNoPartialUpdates() {
        StockReservation reservation = new StockReservation("RES-MISS-C", customer, "CHK-MISS-C");
        reservation.addItem(new StockReservationItem(reservation, product2, 2)); // 102 (missing)
        reservation.addItem(new StockReservationItem(reservation, product1, 5)); // 101 (present)
        product1.setAvailableStock(45);
        product1.setReservedStock(5);

        TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);
        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-MISS-C")).thenReturn(Optional.of(reservation));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);
        when(entityManager.find(Product.class, 102L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(null);

        assertThatThrownBy(() -> inventoryService.confirmReservation("CHK-MISS-C"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Product not found with id: 102");

        // Ascending lock order preserved
        InOrder inOrder = inOrder(entityManager);
        inOrder.verify(entityManager).find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE);
        inOrder.verify(entityManager).find(Product.class, 102L, LockModeType.PESSIMISTIC_WRITE);

        // No partial updates and transaction rolled back
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(product1.getReservedStock()).isEqualTo(5);
        assertThat(product1.getAvailableStock()).isEqualTo(45);
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
        verify(transactionManager).rollback(txStatus);
        verify(transactionManager, never()).commit(any());
    }

    // ==================== 4. Release Reservation Tests ====================

    @Test
    @DisplayName("releaseReservation locks reservation and restores reserved stock back to available pool")
    void releaseReservation_success() {
        StockReservation reservation = new StockReservation("RES-001", customer, "CHK-RELEASE");
        reservation.addItem(new StockReservationItem(reservation, product1, 5));
        product1.setAvailableStock(45);
        product1.setReservedStock(5);

        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-RELEASE")).thenReturn(Optional.of(reservation));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);

        inventoryService.releaseReservation("CHK-RELEASE");

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(product1.getReservedStock()).isEqualTo(0);
        assertThat(product1.getAvailableStock()).isEqualTo(50);

        verify(stockReservationRepository).findByCheckoutReferenceForUpdate("CHK-RELEASE");
        verify(stockReservationRepository, never()).findByCheckoutReference(any());
        verify(productRepository).save(product1);
        verify(stockReservationRepository).save(reservation);
    }

    @Test
    @DisplayName("releaseReservation is idempotent when reservation is already RELEASED or EXPIRED")
    void releaseReservation_alreadyReleasedOrExpired_returnsSilently() {
        StockReservation released = new StockReservation("RES-REL", customer, "CHK-ALREADY-REL");
        released.setStatus(ReservationStatus.RELEASED);
        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-ALREADY-REL")).thenReturn(Optional.of(released));

        inventoryService.releaseReservation("CHK-ALREADY-REL");

        StockReservation expired = new StockReservation("RES-EXP", customer, "CHK-ALREADY-EXP");
        expired.setStatus(ReservationStatus.EXPIRED);
        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-ALREADY-EXP")).thenReturn(Optional.of(expired));

        inventoryService.releaseReservation("CHK-ALREADY-EXP");

        verify(stockReservationRepository).findByCheckoutReferenceForUpdate("CHK-ALREADY-REL");
        verify(stockReservationRepository).findByCheckoutReferenceForUpdate("CHK-ALREADY-EXP");
        verify(stockReservationRepository, never()).findByCheckoutReference(any());
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
    }

    @Test
    @DisplayName("releaseReservation throws BadRequestException when reservation is already COMMITTED")
    void releaseReservation_alreadyCommitted_throwsBadRequest() {
        StockReservation reservation = new StockReservation("RES-001", customer, "CHK-COMMITTED");
        reservation.setStatus(ReservationStatus.COMMITTED);

        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-COMMITTED")).thenReturn(Optional.of(reservation));

        assertThatThrownBy(() -> inventoryService.releaseReservation("CHK-COMMITTED"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Cannot release already committed stock reservation");

        verify(stockReservationRepository).findByCheckoutReferenceForUpdate("CHK-COMMITTED");
        verify(stockReservationRepository, never()).findByCheckoutReference(any());
        verify(productRepository, never()).save(any());
    }

    @Test
    @DisplayName("releaseReservation throws IllegalStateException on stock underflow rather than masking with Math.max")
    void releaseReservation_underflow_throwsIllegalStateException() {
        StockReservation reservation = new StockReservation("RES-001", customer, "CHK-RELEASE-UNDERFLOW");
        reservation.addItem(new StockReservationItem(reservation, product1, 10));
        product1.setReservedStock(2); // Less than item quantity (10)

        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-RELEASE-UNDERFLOW")).thenReturn(Optional.of(reservation));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);

        assertThatThrownBy(() -> inventoryService.releaseReservation("CHK-RELEASE-UNDERFLOW"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Stock underflow detected");

        verify(stockReservationRepository).findByCheckoutReferenceForUpdate("CHK-RELEASE-UNDERFLOW");
        verify(stockReservationRepository, never()).save(any());
    }

    @Test
    @DisplayName("releaseReservation throws ResourceNotFoundException when a product is missing without partial stock restoration")
    void releaseReservation_missingProduct_throwsAndNoPartialRestoration() {
        StockReservation reservation = new StockReservation("RES-MISS-R", customer, "CHK-MISS-R");
        reservation.addItem(new StockReservationItem(reservation, product2, 2)); // 102 (missing)
        reservation.addItem(new StockReservationItem(reservation, product1, 5)); // 101 (present)
        product1.setAvailableStock(45);
        product1.setReservedStock(5);

        when(stockReservationRepository.findByCheckoutReferenceForUpdate("CHK-MISS-R")).thenReturn(Optional.of(reservation));
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);
        when(entityManager.find(Product.class, 102L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(null);

        assertThatThrownBy(() -> inventoryService.releaseReservation("CHK-MISS-R"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Product not found with id: 102");

        // Ascending lock order preserved
        InOrder inOrder = inOrder(entityManager);
        inOrder.verify(entityManager).find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE);
        inOrder.verify(entityManager).find(Product.class, 102L, LockModeType.PESSIMISTIC_WRITE);

        // No partial stock restoration or status mutation
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(product1.getReservedStock()).isEqualTo(5);
        assertThat(product1.getAvailableStock()).isEqualTo(45);
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
    }

    // ==================== 5. Restore Committed Stock Tests ====================

    @Test
    @DisplayName("restoreCommittedStock directly increments availableStock for rejected item")
    void restoreCommittedStock_success() {
        StockRestorationRequest request = new StockRestorationRequest(
                101L, 4, 500L, "SELLER_REJECTED", "STOCK-RESTORE-500"
        );

        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);

        inventoryService.restoreCommittedStock(request);

        assertThat(product1.getAvailableStock()).isEqualTo(54); // 50 + 4
        verify(productRepository).save(product1);
    }

    @Test
    @DisplayName("restoreCommittedStock with non-positive quantity throws BadRequestException")
    void restoreCommittedStock_nonPositiveQty_throwsBadRequest() {
        StockRestorationRequest request = new StockRestorationRequest(
                101L, 0, 500L, "SELLER_REJECTED", "STOCK-RESTORE-500"
        );

        assertThatThrownBy(() -> inventoryService.restoreCommittedStock(request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Restoration quantity must be greater than zero");
    }

    // ==================== 6. Expire Stale Reservations Tests ====================

    @Test
    @DisplayName("expireStaleReservations finds overdue active reservation IDs and restores stock in REQUIRES_NEW transaction")
    void expireStaleReservations_restoresStock() {
        StockReservation reservation = new StockReservation("RES-STALE", customer, "CHK-STALE");
        reservation.setId(99L);
        reservation.setExpiresAt(Instant.now().minus(20, ChronoUnit.MINUTES));
        reservation.addItem(new StockReservationItem(reservation, product1, 10));
        product1.setAvailableStock(40);
        product1.setReservedStock(10);

        TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);
        when(stockReservationRepository.findIdsByStatusAndExpiresAtBefore(eq(ReservationStatus.ACTIVE), any(Instant.class)))
                .thenReturn(List.of(99L));
        when(entityManager.find(StockReservation.class, 99L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(reservation);
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);

        inventoryService.expireStaleReservations();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(product1.getReservedStock()).isEqualTo(0);
        assertThat(product1.getAvailableStock()).isEqualTo(50);

        verify(stockReservationRepository).findIdsByStatusAndExpiresAtBefore(eq(ReservationStatus.ACTIVE), any(Instant.class));
        verify(stockReservationRepository, never()).findByStatusAndExpiresAtBefore(any(), any());
        verify(productRepository).save(product1);
        verify(stockReservationRepository).save(reservation);

        ArgumentCaptor<TransactionDefinition> defCaptor = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager).getTransaction(defCaptor.capture());
        assertThat(defCaptor.getValue().getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        verify(transactionManager).commit(txStatus);
    }

    @Test
    @DisplayName("expireStaleReservations skips reservation if concurrent execution already marked it EXPIRED")
    void expireStaleReservations_alreadyExpiredConcurrently_skipsDoubleRestoration() {
        StockReservation reservation = new StockReservation("RES-STALE", customer, "CHK-STALE");
        reservation.setId(88L);
        reservation.setStatus(ReservationStatus.EXPIRED); // Already marked EXPIRED by concurrent thread

        TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);
        when(stockReservationRepository.findIdsByStatusAndExpiresAtBefore(eq(ReservationStatus.ACTIVE), any(Instant.class)))
                .thenReturn(List.of(88L));
        when(entityManager.find(StockReservation.class, 88L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(reservation);

        inventoryService.expireStaleReservations();

        // Verify product was not touched again (prevents double stock restoration)
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
        verify(transactionManager).commit(txStatus);
    }

    @Test
    @DisplayName("expireStaleReservations skips ACTIVE reservation if expiresAt was extended into the future before lock")
    void expireStaleReservations_expiryExtendedAfterFetch_skipsExpiry() {
        StockReservation reservation = new StockReservation("RES-EXTENDED", customer, "CHK-EXTENDED");
        reservation.setId(89L);
        reservation.setStatus(ReservationStatus.ACTIVE);
        reservation.setExpiresAt(Instant.now().plus(10, ChronoUnit.MINUTES));
        reservation.addItem(new StockReservationItem(reservation, product1, 5));
        product1.setAvailableStock(45);
        product1.setReservedStock(5);

        TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);
        when(stockReservationRepository.findIdsByStatusAndExpiresAtBefore(eq(ReservationStatus.ACTIVE), any(Instant.class)))
                .thenReturn(List.of(89L));
        when(entityManager.find(StockReservation.class, 89L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(reservation);

        inventoryService.expireStaleReservations();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(product1.getReservedStock()).isEqualTo(5);
        assertThat(product1.getAvailableStock()).isEqualTo(45);
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
        verify(transactionManager).commit(txStatus);
    }

    @Test
    @DisplayName("expireStaleReservations skips ACTIVE reservation if expiresAt is null under lock")
    void expireStaleReservations_nullExpiresAt_skipsExpiry() {
        StockReservation reservation = new StockReservation("RES-NULL-EXP", customer, "CHK-NULL-EXP");
        reservation.setId(90L);
        reservation.setStatus(ReservationStatus.ACTIVE);
        reservation.setExpiresAt(null);
        reservation.addItem(new StockReservationItem(reservation, product1, 5));
        product1.setAvailableStock(45);
        product1.setReservedStock(5);

        TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);
        when(stockReservationRepository.findIdsByStatusAndExpiresAtBefore(eq(ReservationStatus.ACTIVE), any(Instant.class)))
                .thenReturn(List.of(90L));
        when(entityManager.find(StockReservation.class, 90L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(reservation);

        inventoryService.expireStaleReservations();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(product1.getReservedStock()).isEqualTo(5);
        assertThat(product1.getAvailableStock()).isEqualTo(45);
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
        verify(transactionManager).commit(txStatus);
    }

    @Test
    @DisplayName("expireStaleReservations rolls back failing reservation with missing product without partial restoration")
    void expireStaleReservations_missingProduct_rollsBackOnlyFailedWithoutPartialRestoration() {
        StockReservation reservation = new StockReservation("RES-MISS-E", customer, "CHK-MISS-E");
        reservation.setId(77L);
        reservation.setExpiresAt(Instant.now().minus(20, ChronoUnit.MINUTES));
        reservation.addItem(new StockReservationItem(reservation, product2, 3)); // 102 (missing)
        reservation.addItem(new StockReservationItem(reservation, product1, 10)); // 101 (present)
        product1.setAvailableStock(40);
        product1.setReservedStock(10);

        TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus);
        when(stockReservationRepository.findIdsByStatusAndExpiresAtBefore(eq(ReservationStatus.ACTIVE), any(Instant.class)))
                .thenReturn(List.of(77L));
        when(entityManager.find(StockReservation.class, 77L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(reservation);
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);
        when(entityManager.find(Product.class, 102L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(null);

        // Failure is contained and logged so batch expiry can proceed with other reservations
        inventoryService.expireStaleReservations();

        // Ascending lock order preserved after reservation lock
        InOrder inOrder = inOrder(entityManager);
        inOrder.verify(entityManager).find(StockReservation.class, 77L, LockModeType.PESSIMISTIC_WRITE);
        inOrder.verify(entityManager).find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE);
        inOrder.verify(entityManager).find(Product.class, 102L, LockModeType.PESSIMISTIC_WRITE);

        // Failed transaction rolled back with no partial stock restoration or status mutation
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(product1.getReservedStock()).isEqualTo(10);
        assertThat(product1.getAvailableStock()).isEqualTo(40);
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
        verify(transactionManager).rollback(txStatus);
        verify(transactionManager, never()).commit(txStatus);
    }

    @Test
    @DisplayName("expireStaleReservations processes each reservation independently so one failure does not block later expiries")
    void expireStaleReservations_oneFails_rollsBackOnlyFailedAndProcessesRemaining() {
        // First reservation (77L) fails due to missing product 102
        StockReservation failingRes = new StockReservation("RES-FAIL-E", customer, "CHK-FAIL-E");
        failingRes.setId(77L);
        failingRes.setExpiresAt(Instant.now().minus(25, ChronoUnit.MINUTES));
        failingRes.addItem(new StockReservationItem(failingRes, product2, 2)); // 102 (missing)

        // Second reservation (99L) is valid and must still expire in its own transaction
        StockReservation validRes = new StockReservation("RES-OK-E", customer, "CHK-OK-E");
        validRes.setId(99L);
        validRes.setExpiresAt(Instant.now().minus(20, ChronoUnit.MINUTES));
        validRes.addItem(new StockReservationItem(validRes, product1, 6));
        product1.setAvailableStock(44);
        product1.setReservedStock(6);

        TransactionStatus txStatus1 = mock(TransactionStatus.class);
        TransactionStatus txStatus2 = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any())).thenReturn(txStatus1, txStatus2);
        when(stockReservationRepository.findIdsByStatusAndExpiresAtBefore(eq(ReservationStatus.ACTIVE), any(Instant.class)))
                .thenReturn(List.of(77L, 99L));
        when(entityManager.find(StockReservation.class, 77L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(failingRes);
        when(entityManager.find(Product.class, 102L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(null);
        when(entityManager.find(StockReservation.class, 99L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(validRes);
        when(entityManager.find(Product.class, 101L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(product1);

        inventoryService.expireStaleReservations();

        // Both reservations ran in independent PROPAGATION_REQUIRES_NEW transactions
        ArgumentCaptor<TransactionDefinition> defCaptor = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager, times(2)).getTransaction(defCaptor.capture());
        assertThat(defCaptor.getAllValues())
                .allMatch(def -> def.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        // First rolled back; second committed
        verify(transactionManager).rollback(txStatus1);
        verify(transactionManager, never()).commit(txStatus1);
        verify(transactionManager).commit(txStatus2);
        verify(transactionManager, never()).rollback(txStatus2);

        // First remained ACTIVE; second became EXPIRED and restored stock
        assertThat(failingRes.getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(validRes.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(product1.getReservedStock()).isEqualTo(0);
        assertThat(product1.getAvailableStock()).isEqualTo(50);
        verify(productRepository).save(product1);
        verify(stockReservationRepository).save(validRes);
        verify(stockReservationRepository, never()).save(failingRes);
    }

    @Test
    @DisplayName("expireStaleReservations starts no transactions when there are no overdue reservations")
    void expireStaleReservations_emptyList_doesNotStartTransaction() {
        when(stockReservationRepository.findIdsByStatusAndExpiresAtBefore(eq(ReservationStatus.ACTIVE), any(Instant.class)))
                .thenReturn(List.of());

        inventoryService.expireStaleReservations();

        verifyNoInteractions(transactionManager);
        verify(productRepository, never()).save(any());
        verify(stockReservationRepository, never()).save(any());
    }
}
