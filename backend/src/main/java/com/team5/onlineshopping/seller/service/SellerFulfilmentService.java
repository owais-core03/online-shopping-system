package com.team5.onlineshopping.seller.service;

import com.team5.onlineshopping.audit.entity.StatusHistory;
import com.team5.onlineshopping.audit.repository.StatusHistoryRepository;
import com.team5.onlineshopping.common.enums.DeliveryStatus;
import com.team5.onlineshopping.common.enums.OrderItemStatus;
import com.team5.onlineshopping.common.enums.PaymentStatus;
import com.team5.onlineshopping.common.exception.BadRequestException;
import com.team5.onlineshopping.common.exception.ResourceNotFoundException;
import com.team5.onlineshopping.inventory.dto.StockRestorationRequest;
import com.team5.onlineshopping.inventory.service.InventoryService;
import com.team5.onlineshopping.order.entity.Order;
import com.team5.onlineshopping.order.entity.OrderItem;
import com.team5.onlineshopping.order.repository.OrderItemRepository;
import com.team5.onlineshopping.order.repository.OrderRepository;
import com.team5.onlineshopping.order.service.OrderStatusService;
import com.team5.onlineshopping.refund.dto.RefundRequestDto;
import com.team5.onlineshopping.refund.service.RefundService;
import com.team5.onlineshopping.seller.dto.CreateShipmentRequest;
import com.team5.onlineshopping.seller.dto.SellerItemDecisionRequest;
import com.team5.onlineshopping.seller.dto.SellerItemPackRequest;
import com.team5.onlineshopping.seller.dto.SellerOrderItemResponse;
import com.team5.onlineshopping.seller.dto.ShipmentHandoverRequest;
import com.team5.onlineshopping.seller.dto.ShipmentResponse;
import com.team5.onlineshopping.shipment.entity.Shipment;
import com.team5.onlineshopping.shipment.entity.ShipmentItem;
import com.team5.onlineshopping.shipment.repository.ShipmentItemRepository;
import com.team5.onlineshopping.shipment.repository.ShipmentRepository;
import com.team5.onlineshopping.user.entity.User;
import com.team5.onlineshopping.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class SellerFulfilmentService {

    private final OrderItemRepository orderItemRepository;
    private final OrderRepository orderRepository;
    private final ShipmentRepository shipmentRepository;
    private final ShipmentItemRepository shipmentItemRepository;
    private final StatusHistoryRepository statusHistoryRepository;
    private final UserRepository userRepository;
    private final OrderStatusService orderStatusService;
    private final RefundService refundService;
    private final InventoryService inventoryService;

    @Autowired
    public SellerFulfilmentService(OrderItemRepository orderItemRepository,
                                  OrderRepository orderRepository,
                                  ShipmentRepository shipmentRepository,
                                  ShipmentItemRepository shipmentItemRepository,
                                  StatusHistoryRepository statusHistoryRepository,
                                  UserRepository userRepository,
                                  OrderStatusService orderStatusService,
                                  InventoryService inventoryService,
                                  @Autowired(required = false) RefundService refundService) {
        this.orderItemRepository = orderItemRepository;
        this.orderRepository = orderRepository;
        this.shipmentRepository = shipmentRepository;
        this.shipmentItemRepository = shipmentItemRepository;
        this.statusHistoryRepository = statusHistoryRepository;
        this.userRepository = userRepository;
        this.orderStatusService = orderStatusService;
        this.inventoryService = java.util.Objects.requireNonNull(inventoryService, "inventoryService must not be null");
        this.refundService = refundService;
    }

    /**
     * Lists order items belonging to the authenticated seller, optionally filtered by status.
     */
    @Transactional(readOnly = true)
    public List<SellerOrderItemResponse> getSellerOrderItems(Long sellerId, OrderItemStatus status) {
        List<OrderItem> items;
        if (status != null) {
            items = orderItemRepository.findBySellerIdAndItemStatus(sellerId, status);
        } else {
            items = orderItemRepository.findBySellerId(sellerId);
        }
        return items.stream().map(this::mapToItemResponse).toList();
    }

    /**
     * Accepts or rejects an order item in PENDING_SELLER_ACCEPTANCE status.
     * Acceptance requires order paymentStatus == CAPTURED.
     * Rejection triggers RefundService contract and recalculates parent order status.
     */
    @Transactional
    public SellerOrderItemResponse decideOrderItem(Long sellerId, Long orderItemId, SellerItemDecisionRequest request) {
        OrderItem item = getSellerOwnedOrderItem(sellerId, orderItemId);

        if (item.getItemStatus() != OrderItemStatus.PENDING_SELLER_ACCEPTANCE) {
            throw new BadRequestException("Only order items in PENDING_SELLER_ACCEPTANCE status can be decided. Current status: " + item.getItemStatus());
        }

        String decision = request.getDecision();
        if (decision == null) {
            throw new BadRequestException("Decision is required: must be ACCEPT or REJECT");
        }

        if ("ACCEPT".equalsIgnoreCase(decision)) {
            // Rule: Acceptance is allowed only when parent order's payment status is CAPTURED
            if (item.getOrder().getPaymentStatus() != PaymentStatus.CAPTURED) {
                throw new BadRequestException("Order item cannot be accepted because parent order payment status is "
                        + item.getOrder().getPaymentStatus() + ". Payment must be CAPTURED.");
            }

            item.setItemStatus(OrderItemStatus.PROCESSING);
            OrderItem saved = orderItemRepository.save(item);

            orderStatusService.recalculateAndSave(item.getOrder().getId());

            statusHistoryRepository.save(new StatusHistory(
                    "ORDER_ITEM",
                    item.getId(),
                    OrderItemStatus.PENDING_SELLER_ACCEPTANCE.name(),
                    OrderItemStatus.PROCESSING.name(),
                    item.getSeller(),
                    "Seller accepted order item"
            ));

            return mapToItemResponse(saved);

        } else if ("REJECT".equalsIgnoreCase(decision)) {
            if (request.getRejectionReason() == null || request.getRejectionReason().trim().isEmpty()) {
                throw new BadRequestException("Rejection reason is required when rejecting an order item");
            }

            item.setItemStatus(OrderItemStatus.REJECTED);
            OrderItem saved = orderItemRepository.save(item);

            orderStatusService.recalculateAndSave(item.getOrder().getId());

            // Contract integration: trigger refund via shared RefundService if present
            if (refundService != null) {
                String idempotencyKey = "REF-REJECT-ITEM-" + item.getId();
                RefundRequestDto refundRequest = new RefundRequestDto(
                        item.getOrder().getId(),
                        item.getId(),
                        null,
                        item.getNetPaidAmount(),
                        "SELLER_REJECTED: " + request.getRejectionReason().trim(),
                        idempotencyKey
                );
                refundService.initiateRefund(refundRequest);
            }

            // Mandatory contract integration: restore committed stock via InventoryService
            String stockMovementRef = "STOCK-RESTORE-REJECT-ITEM-" + item.getId();
            StockRestorationRequest restorationRequest = new StockRestorationRequest(
                    item.getProduct().getId(),
                    item.getQuantity(),
                    item.getId(),
                    "SELLER_REJECTED: " + request.getRejectionReason().trim(),
                    stockMovementRef
            );
            inventoryService.restoreCommittedStock(restorationRequest);

            statusHistoryRepository.save(new StatusHistory(
                    "ORDER_ITEM",
                    item.getId(),
                    OrderItemStatus.PENDING_SELLER_ACCEPTANCE.name(),
                    OrderItemStatus.REJECTED.name(),
                    item.getSeller(),
                    request.getRejectionReason().trim()
            ));

            return mapToItemResponse(saved);

        } else {
            throw new BadRequestException("Invalid decision: must be ACCEPT or REJECT");
        }
    }

    /**
     * Marks an order item as PACKED. Allowed only from PROCESSING status.
     */
    @Transactional
    public SellerOrderItemResponse packOrderItem(Long sellerId, Long orderItemId, SellerItemPackRequest request) {
        OrderItem item = getSellerOwnedOrderItem(sellerId, orderItemId);

        if (item.getItemStatus() != OrderItemStatus.PROCESSING) {
            throw new BadRequestException("Only order items in PROCESSING status can be packed. Current status: " + item.getItemStatus());
        }

        item.setItemStatus(OrderItemStatus.PACKED);
        OrderItem saved = orderItemRepository.save(item);

        orderStatusService.recalculateAndSave(item.getOrder().getId());

        String notes = request != null && request.getPackagingNotes() != null
                ? request.getPackagingNotes() : "Seller packed order item";
        statusHistoryRepository.save(new StatusHistory(
                "ORDER_ITEM",
                item.getId(),
                OrderItemStatus.PROCESSING.name(),
                OrderItemStatus.PACKED.name(),
                item.getSeller(),
                notes
        ));

        return mapToItemResponse(saved);
    }

    /**
     * Creates a shipment package from seller's PACKED order items belonging to the same order.
     * Enforces single-seller, single-order invariant and prevents duplicate shipment assignments.
     */
    @Transactional
    public ShipmentResponse createShipment(Long sellerId, CreateShipmentRequest request) {
        if (request.getOrderItemIds() == null || request.getOrderItemIds().isEmpty()) {
            throw new BadRequestException("Shipment must contain at least one order item ID");
        }

        Order order = orderRepository.findById(request.getOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + request.getOrderId()));

        User seller = userRepository.findById(sellerId)
                .orElseThrow(() -> new ResourceNotFoundException("Seller not found with id: " + sellerId));

        List<OrderItem> itemsToShip = new ArrayList<>();
        for (Long itemId : request.getOrderItemIds()) {
            OrderItem item = orderItemRepository.findById(itemId)
                    .orElseThrow(() -> new ResourceNotFoundException("Order item not found with id: " + itemId));

            // Invariant: Must belong to authenticated seller
            if (!item.getSeller().getId().equals(sellerId)) {
                throw new BadRequestException("Order item " + itemId + " does not belong to authenticated seller");
            }

            // Invariant: Must belong to the same parent order
            if (!item.getOrder().getId().equals(request.getOrderId())) {
                throw new BadRequestException("Order item " + itemId + " does not belong to order " + request.getOrderId());
            }

            // Invariant: Must be in PACKED status
            if (item.getItemStatus() != OrderItemStatus.PACKED) {
                throw new BadRequestException("Order item " + itemId + " must be PACKED before shipment creation. Current status: " + item.getItemStatus());
            }

            // Invariant: Prevent an OrderItem from being linked to multiple shipments
            List<ShipmentItem> existingLinks = shipmentItemRepository.findByOrderItemId(itemId);
            if (!existingLinks.isEmpty()) {
                throw new BadRequestException("Order item " + itemId + " is already assigned to an existing shipment");
            }

            itemsToShip.add(item);
        }

        // Generate secure unique shipment identifier (not timestamp)
        String uniqueSuffix = UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
        String shipmentNumber = "SHP-" + uniqueSuffix;

        Shipment shipment = new Shipment(shipmentNumber, order, seller);
        shipment.setDeliveryStatus(DeliveryStatus.UNASSIGNED);

        for (OrderItem item : itemsToShip) {
            ShipmentItem shipmentItem = new ShipmentItem(shipment, item, item.getQuantity());
            shipment.addItem(shipmentItem);
        }

        Shipment savedShipment = shipmentRepository.save(shipment);

        statusHistoryRepository.save(new StatusHistory(
                "SHIPMENT",
                savedShipment.getId(),
                null,
                DeliveryStatus.UNASSIGNED.name(),
                seller,
                "Shipment package created with " + itemsToShip.size() + " items"
        ));

        return mapToShipmentResponse(savedShipment);
    }

    /**
     * Hands over an assigned shipment to courier. Allowed only when deliveryStatus is ASSIGNED.
     * Transitions shipment to PICKED_UP and linked items to DISPATCHED.
     */
    @Transactional
    public ShipmentResponse handoverShipment(Long sellerId, Long shipmentId, ShipmentHandoverRequest request) {
        Shipment shipment = getSellerOwnedShipment(sellerId, shipmentId);

        // Handover rule: allowed only when shipment is ASSIGNED to a delivery agent
        if (shipment.getDeliveryStatus() != DeliveryStatus.ASSIGNED) {
            throw new BadRequestException("Handover is allowed only when shipment status is ASSIGNED. Current status: "
                    + shipment.getDeliveryStatus());
        }

        shipment.setDeliveryStatus(DeliveryStatus.PICKED_UP);
        shipment.setDispatchedAt(Instant.now());
        if (request != null && request.getNotes() != null) {
            shipment.setNotes(request.getNotes().trim());
        }

        // Update all linked order items to DISPATCHED
        List<ShipmentItem> shipmentItems = shipmentItemRepository.findByShipmentId(shipment.getId());
        for (ShipmentItem sItem : shipmentItems) {
            OrderItem orderItem = sItem.getOrderItem();
            orderItem.setItemStatus(OrderItemStatus.DISPATCHED);
            orderItemRepository.save(orderItem);

            statusHistoryRepository.save(new StatusHistory(
                    "ORDER_ITEM",
                    orderItem.getId(),
                    OrderItemStatus.PACKED.name(),
                    OrderItemStatus.DISPATCHED.name(),
                    shipment.getSeller(),
                    "Item dispatched via handover ref: " + (request != null ? request.getHandoverReference() : "N/A")
            ));
        }

        Shipment savedShipment = shipmentRepository.save(shipment);

        // Recalculate parent order status
        orderStatusService.recalculateAndSave(shipment.getOrder().getId());

        statusHistoryRepository.save(new StatusHistory(
                "SHIPMENT",
                savedShipment.getId(),
                DeliveryStatus.ASSIGNED.name(),
                DeliveryStatus.PICKED_UP.name(),
                shipment.getSeller(),
                "Package handed over to delivery agent. Ref: " + (request != null ? request.getHandoverReference() : "N/A")
        ));

        return mapToShipmentResponse(savedShipment);
    }

    // ==================== HELPER METHODS ====================

    private OrderItem getSellerOwnedOrderItem(Long sellerId, Long orderItemId) {
        OrderItem item = orderItemRepository.findById(orderItemId)
                .orElseThrow(() -> new ResourceNotFoundException("Order item not found with id: " + orderItemId));

        if (!item.getSeller().getId().equals(sellerId)) {
            // Ownership boundary: return not found to avoid leaking item existence to unauthorized sellers
            throw new ResourceNotFoundException("Order item not found with id: " + orderItemId);
        }
        return item;
    }

    private Shipment getSellerOwnedShipment(Long sellerId, Long shipmentId) {
        Shipment shipment = shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment not found with id: " + shipmentId));

        if (!shipment.getSeller().getId().equals(sellerId)) {
            throw new ResourceNotFoundException("Shipment not found with id: " + shipmentId);
        }
        return shipment;
    }

    private SellerOrderItemResponse mapToItemResponse(OrderItem item) {
        return new SellerOrderItemResponse(
                item.getId(),
                item.getOrder().getId(),
                item.getOrder().getOrderNumber(),
                item.getProduct().getId(),
                item.getProduct().getName(),
                item.getQuantity(),
                item.getUnitPrice(),
                item.getAllocatedDiscount(),
                item.getNetPaidAmount(),
                item.getItemStatus(),
                item.getDeliveredAt(),
                item.getCreatedAt()
        );
    }

    private ShipmentResponse mapToShipmentResponse(Shipment shipment) {
        List<Long> itemIds = shipment.getItems() != null
                ? shipment.getItems().stream().map(si -> si.getOrderItem().getId()).toList()
                : List.of();

        Long deliveryAgentId = shipment.getDeliveryAgent() != null ? shipment.getDeliveryAgent().getId() : null;

        return new ShipmentResponse(
                shipment.getId(),
                shipment.getShipmentNumber(),
                shipment.getOrder().getId(),
                shipment.getSeller().getId(),
                deliveryAgentId,
                shipment.getDeliveryStatus(),
                shipment.getTrackingNumber(),
                shipment.getNotes(),
                shipment.getDispatchedAt(),
                shipment.getDeliveredAt(),
                itemIds
        );
    }
}

