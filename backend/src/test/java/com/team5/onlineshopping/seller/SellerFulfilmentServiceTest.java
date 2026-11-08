package com.team5.onlineshopping.seller;

import com.team5.onlineshopping.audit.entity.StatusHistory;
import com.team5.onlineshopping.audit.repository.StatusHistoryRepository;
import com.team5.onlineshopping.common.enums.DeliveryStatus;
import com.team5.onlineshopping.common.enums.OrderItemStatus;
import com.team5.onlineshopping.common.enums.PaymentMethod;
import com.team5.onlineshopping.common.enums.PaymentStatus;
import com.team5.onlineshopping.common.enums.Role;
import com.team5.onlineshopping.common.exception.BadRequestException;
import com.team5.onlineshopping.common.exception.ResourceNotFoundException;
import com.team5.onlineshopping.inventory.dto.StockRestorationRequest;
import com.team5.onlineshopping.inventory.service.InventoryService;
import com.team5.onlineshopping.order.entity.Order;
import com.team5.onlineshopping.order.entity.OrderItem;
import com.team5.onlineshopping.order.repository.OrderItemRepository;
import com.team5.onlineshopping.order.repository.OrderRepository;
import com.team5.onlineshopping.order.service.OrderStatusService;
import com.team5.onlineshopping.product.entity.Product;
import com.team5.onlineshopping.refund.dto.RefundRequestDto;
import com.team5.onlineshopping.refund.service.RefundService;
import com.team5.onlineshopping.seller.dto.CreateShipmentRequest;
import com.team5.onlineshopping.seller.dto.SellerItemDecisionRequest;
import com.team5.onlineshopping.seller.dto.SellerItemPackRequest;
import com.team5.onlineshopping.seller.dto.SellerOrderItemResponse;
import com.team5.onlineshopping.seller.dto.ShipmentHandoverRequest;
import com.team5.onlineshopping.seller.dto.ShipmentResponse;
import com.team5.onlineshopping.seller.service.SellerFulfilmentService;
import com.team5.onlineshopping.shipment.entity.Shipment;
import com.team5.onlineshopping.shipment.entity.ShipmentItem;
import com.team5.onlineshopping.shipment.repository.ShipmentItemRepository;
import com.team5.onlineshopping.shipment.repository.ShipmentRepository;
import com.team5.onlineshopping.user.entity.User;
import com.team5.onlineshopping.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("SellerFulfilmentService Unit Tests")
class SellerFulfilmentServiceTest {

    @Mock
    private OrderItemRepository orderItemRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ShipmentRepository shipmentRepository;

    @Mock
    private ShipmentItemRepository shipmentItemRepository;

    @Mock
    private StatusHistoryRepository statusHistoryRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private OrderStatusService orderStatusService;

    @Mock
    private RefundService refundService;

    @Mock
    private InventoryService inventoryService;

    @InjectMocks
    private SellerFulfilmentService sellerFulfilmentService;

    private User seller;
    private User otherSeller;
    private User customer;
    private Order order;
    private Product product;
    private OrderItem orderItem;

    @BeforeEach
    void setUp() {
        seller = new User("seller@example.com", "hash", "Acme Store", "1234567890", Role.SELLER);
        seller.setId(10L);

        otherSeller = new User("other@example.com", "hash", "Other Store", "0987654321", Role.SELLER);
        otherSeller.setId(20L);

        customer = new User("cust@example.com", "hash", "John Doe", "1122334455", Role.CUSTOMER);
        customer.setId(1L);

        order = new Order("ORD-001", customer, new BigDecimal("100.00"), BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("100.00"), PaymentMethod.CREDIT_CARD, "{\"city\":\"Bangalore\"}");
        order.setId(100L);
        order.setPaymentStatus(PaymentStatus.CAPTURED);

        product = new Product(seller, "Laptop Stand", "BrandX", "Accessories", "Sturdy stand",
                "{}", new BigDecimal("50.00"), 10);
        product.setId(50L);

        orderItem = new OrderItem(order, product, seller, 2, new BigDecimal("50.00"), BigDecimal.ZERO);
        orderItem.setId(500L);
        orderItem.setItemStatus(OrderItemStatus.PENDING_SELLER_ACCEPTANCE);
    }

    // 1. Listing tests
    @Test
    @DisplayName("Listing without status returns all seller's order items")
    void getSellerOrderItems_withoutStatus_returnsSellerItems() {
        when(orderItemRepository.findBySellerId(10L)).thenReturn(List.of(orderItem));

        List<SellerOrderItemResponse> result = sellerFulfilmentService.getSellerOrderItems(10L, null);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getOrderItemId()).isEqualTo(500L);
        assertThat(result.get(0).getItemStatus()).isEqualTo(OrderItemStatus.PENDING_SELLER_ACCEPTANCE);
        verify(orderItemRepository).findBySellerId(10L);
    }

    @Test
    @DisplayName("Listing with status filter returns only matching items")
    void getSellerOrderItems_withStatusFilter_returnsFilteredItems() {
        when(orderItemRepository.findBySellerIdAndItemStatus(10L, OrderItemStatus.PENDING_SELLER_ACCEPTANCE))
                .thenReturn(List.of(orderItem));

        List<SellerOrderItemResponse> result = sellerFulfilmentService.getSellerOrderItems(10L, OrderItemStatus.PENDING_SELLER_ACCEPTANCE);

        assertThat(result).hasSize(1);
        verify(orderItemRepository).findBySellerIdAndItemStatus(10L, OrderItemStatus.PENDING_SELLER_ACCEPTANCE);
    }

    // 2. Decision tests: Accept
    @Test
    @DisplayName("Accepting item when payment is CAPTURED succeeds and updates item to PROCESSING")
    void decideOrderItem_accept_whenPaymentCaptured_success() {
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));
        when(orderItemRepository.save(any(OrderItem.class))).thenAnswer(invocation -> invocation.getArgument(0));

        SellerItemDecisionRequest request = new SellerItemDecisionRequest("ACCEPT", null);
        SellerOrderItemResponse response = sellerFulfilmentService.decideOrderItem(10L, 500L, request);

        assertThat(response.getItemStatus()).isEqualTo(OrderItemStatus.PROCESSING);
        verify(orderStatusService).recalculateAndSave(100L);
        verify(statusHistoryRepository).save(any(StatusHistory.class));
    }

    @Test
    @DisplayName("Accepting item when payment is NOT CAPTURED throws BadRequestException")
    void decideOrderItem_accept_whenPaymentNotCaptured_throwsBadRequest() {
        order.setPaymentStatus(PaymentStatus.PENDING);
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));

        SellerItemDecisionRequest request = new SellerItemDecisionRequest("ACCEPT", null);

        assertThatThrownBy(() -> sellerFulfilmentService.decideOrderItem(10L, 500L, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Payment must be CAPTURED");

        verify(orderItemRepository, never()).save(any());
        verify(orderStatusService, never()).recalculateAndSave(any());
    }

    @Test
    @DisplayName("Accepting item that is not PENDING_SELLER_ACCEPTANCE throws BadRequestException")
    void decideOrderItem_accept_whenNotPendingSellerAcceptance_throwsBadRequest() {
        orderItem.setItemStatus(OrderItemStatus.PROCESSING);
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));

        SellerItemDecisionRequest request = new SellerItemDecisionRequest("ACCEPT", null);

        assertThatThrownBy(() -> sellerFulfilmentService.decideOrderItem(10L, 500L, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Only order items in PENDING_SELLER_ACCEPTANCE status can be decided");
    }

    // 3. Decision tests: Reject
    @Test
    @DisplayName("Rejecting item with valid reason triggers refund, committed stock restoration, and updates status to REJECTED")
    void decideOrderItem_reject_withValidReason_triggersRefundAndOrderStatus() {
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));
        when(orderItemRepository.save(any(OrderItem.class))).thenAnswer(invocation -> invocation.getArgument(0));

        SellerItemDecisionRequest request = new SellerItemDecisionRequest("REJECT", "Out of stock in warehouse");
        SellerOrderItemResponse response = sellerFulfilmentService.decideOrderItem(10L, 500L, request);

        assertThat(response.getItemStatus()).isEqualTo(OrderItemStatus.REJECTED);
        verify(orderStatusService).recalculateAndSave(100L);

        ArgumentCaptor<RefundRequestDto> captor = ArgumentCaptor.forClass(RefundRequestDto.class);
        verify(refundService).initiateRefund(captor.capture());
        assertThat(captor.getValue().getOrderItemId()).isEqualTo(500L);
        assertThat(captor.getValue().getAmount()).isEqualTo(new BigDecimal("100.00"));
        assertThat(captor.getValue().getIdempotencyKey()).isEqualTo("REF-REJECT-ITEM-500");

        ArgumentCaptor<StockRestorationRequest> stockCaptor = ArgumentCaptor.forClass(StockRestorationRequest.class);
        verify(inventoryService).restoreCommittedStock(stockCaptor.capture());
        assertThat(stockCaptor.getValue().getProductId()).isEqualTo(50L);
        assertThat(stockCaptor.getValue().getQuantity()).isEqualTo(2);
        assertThat(stockCaptor.getValue().getOrderItemId()).isEqualTo(500L);
        assertThat(stockCaptor.getValue().getIdempotencyKey()).isEqualTo("STOCK-RESTORE-REJECT-ITEM-500");
        assertThat(stockCaptor.getValue().getReason()).contains("Out of stock in warehouse");

        // Verify that active reservation release is NOT called for committed stock
        verify(inventoryService, never()).releaseReservation(any());
    }

    @Test
    @DisplayName("Rejecting an item that is already REJECTED throws BadRequestException and does not trigger duplicate refund or stock restoration")
    void decideOrderItem_reject_whenAlreadyRejected_throwsBadRequest_andNeverTriggersDuplicateRefund() {
        orderItem.setItemStatus(OrderItemStatus.REJECTED);
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));

        SellerItemDecisionRequest request = new SellerItemDecisionRequest("REJECT", "Already rejected");

        assertThatThrownBy(() -> sellerFulfilmentService.decideOrderItem(10L, 500L, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Only order items in PENDING_SELLER_ACCEPTANCE status can be decided");

        verify(refundService, never()).initiateRefund(any());
        verify(inventoryService, never()).restoreCommittedStock(any());
        verify(inventoryService, never()).releaseReservation(any());
        verify(orderStatusService, never()).recalculateAndSave(any());
    }

    @Test
    @DisplayName("Rejecting item without reason throws BadRequestException")
    void decideOrderItem_reject_withoutReason_throwsBadRequest() {
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));

        SellerItemDecisionRequest request = new SellerItemDecisionRequest("REJECT", "   ");

        assertThatThrownBy(() -> sellerFulfilmentService.decideOrderItem(10L, 500L, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Rejection reason is required");

        verify(refundService, never()).initiateRefund(any());
        verify(inventoryService, never()).restoreCommittedStock(any());
    }

    @Test
    @DisplayName("Unauthorized seller accessing another seller's item throws ResourceNotFoundException")
    void decideOrderItem_unauthorizedSeller_throwsResourceNotFound() {
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));

        SellerItemDecisionRequest request = new SellerItemDecisionRequest("ACCEPT", null);

        assertThatThrownBy(() -> sellerFulfilmentService.decideOrderItem(20L, 500L, request))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Order item not found");
    }

    @Test
    @DisplayName("Invalid decision string throws BadRequestException")
    void decideOrderItem_invalidDecisionString_throwsBadRequest() {
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));

        SellerItemDecisionRequest request = new SellerItemDecisionRequest("MAYBE", null);

        assertThatThrownBy(() -> sellerFulfilmentService.decideOrderItem(10L, 500L, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Invalid decision");
    }

    // 4. Packing tests
    @Test
    @DisplayName("Packing item in PROCESSING status succeeds and marks it PACKED")
    void packOrderItem_whenProcessing_success() {
        orderItem.setItemStatus(OrderItemStatus.PROCESSING);
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));
        when(orderItemRepository.save(any(OrderItem.class))).thenAnswer(invocation -> invocation.getArgument(0));

        SellerItemPackRequest request = new SellerItemPackRequest(new BigDecimal("1.50"), "Carefully padded");
        SellerOrderItemResponse response = sellerFulfilmentService.packOrderItem(10L, 500L, request);

        assertThat(response.getItemStatus()).isEqualTo(OrderItemStatus.PACKED);
        verify(orderStatusService).recalculateAndSave(100L);
        verify(statusHistoryRepository).save(any(StatusHistory.class));
    }

    @Test
    @DisplayName("Packing item not in PROCESSING status throws BadRequestException")
    void packOrderItem_whenNotProcessing_throwsBadRequest() {
        orderItem.setItemStatus(OrderItemStatus.PENDING_SELLER_ACCEPTANCE);
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));

        SellerItemPackRequest request = new SellerItemPackRequest(new BigDecimal("1.50"), null);

        assertThatThrownBy(() -> sellerFulfilmentService.packOrderItem(10L, 500L, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Only order items in PROCESSING status can be packed");
    }

    // 5. Shipment creation tests
    @Test
    @DisplayName("Creating shipment with valid PACKED items succeeds and returns UNASSIGNED shipment")
    void createShipment_validPackedItems_success() {
        orderItem.setItemStatus(OrderItemStatus.PACKED);

        when(orderRepository.findById(100L)).thenReturn(Optional.of(order));
        when(userRepository.findById(10L)).thenReturn(Optional.of(seller));
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));
        when(shipmentItemRepository.findByOrderItemId(500L)).thenReturn(Collections.emptyList());
        when(shipmentRepository.save(any(Shipment.class))).thenAnswer(invocation -> {
            Shipment s = invocation.getArgument(0);
            s.setId(999L);
            return s;
        });

        CreateShipmentRequest request = new CreateShipmentRequest(100L, List.of(500L));
        ShipmentResponse response = sellerFulfilmentService.createShipment(10L, request);

        assertThat(response.getShipmentId()).isEqualTo(999L);
        assertThat(response.getShipmentNumber()).startsWith("SHP-");
        assertThat(response.getDeliveryStatus()).isEqualTo(DeliveryStatus.UNASSIGNED);
        assertThat(response.getOrderItemIds()).containsExactly(500L);
    }

    @Test
    @DisplayName("Creating shipment with items from mixed sellers throws BadRequestException")
    void createShipment_mixedSellers_throwsBadRequest() {
        OrderItem item2 = new OrderItem(order, product, otherSeller, 1, new BigDecimal("50.00"), BigDecimal.ZERO);
        item2.setId(501L);
        item2.setItemStatus(OrderItemStatus.PACKED);

        when(orderRepository.findById(100L)).thenReturn(Optional.of(order));
        when(userRepository.findById(10L)).thenReturn(Optional.of(seller));
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));
        when(orderItemRepository.findById(501L)).thenReturn(Optional.of(item2));

        orderItem.setItemStatus(OrderItemStatus.PACKED);

        CreateShipmentRequest request = new CreateShipmentRequest(100L, List.of(500L, 501L));

        assertThatThrownBy(() -> sellerFulfilmentService.createShipment(10L, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("does not belong to authenticated seller");
    }

    @Test
    @DisplayName("Creating shipment with items not in PACKED status throws BadRequestException")
    void createShipment_itemNotPacked_throwsBadRequest() {
        orderItem.setItemStatus(OrderItemStatus.PROCESSING);

        when(orderRepository.findById(100L)).thenReturn(Optional.of(order));
        when(userRepository.findById(10L)).thenReturn(Optional.of(seller));
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));

        CreateShipmentRequest request = new CreateShipmentRequest(100L, List.of(500L));

        assertThatThrownBy(() -> sellerFulfilmentService.createShipment(10L, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("must be PACKED before shipment creation");
    }

    @Test
    @DisplayName("Creating shipment with item already assigned throws BadRequestException")
    void createShipment_itemAlreadyInShipment_throwsBadRequest() {
        orderItem.setItemStatus(OrderItemStatus.PACKED);

        when(orderRepository.findById(100L)).thenReturn(Optional.of(order));
        when(userRepository.findById(10L)).thenReturn(Optional.of(seller));
        when(orderItemRepository.findById(500L)).thenReturn(Optional.of(orderItem));
        when(shipmentItemRepository.findByOrderItemId(500L)).thenReturn(List.of(new ShipmentItem()));

        CreateShipmentRequest request = new CreateShipmentRequest(100L, List.of(500L));

        assertThatThrownBy(() -> sellerFulfilmentService.createShipment(10L, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("already assigned to an existing shipment");
    }

    // 6. Handover tests
    @Test
    @DisplayName("Handover of ASSIGNED shipment updates to PICKED_UP and items to DISPATCHED")
    void handoverShipment_whenAssigned_successAndDispatchesItems() {
        Shipment shipment = new Shipment("SHP-001", order, seller);
        shipment.setId(777L);
        shipment.setDeliveryStatus(DeliveryStatus.ASSIGNED);

        ShipmentItem shipmentItem = new ShipmentItem(shipment, orderItem, 2);
        orderItem.setItemStatus(OrderItemStatus.PACKED);

        when(shipmentRepository.findById(777L)).thenReturn(Optional.of(shipment));
        when(shipmentItemRepository.findByShipmentId(777L)).thenReturn(List.of(shipmentItem));
        when(shipmentRepository.save(any(Shipment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ShipmentHandoverRequest request = new ShipmentHandoverRequest("HO-99", "Signed manifest");
        ShipmentResponse response = sellerFulfilmentService.handoverShipment(10L, 777L, request);

        assertThat(response.getDeliveryStatus()).isEqualTo(DeliveryStatus.PICKED_UP);
        assertThat(response.getDispatchedAt()).isNotNull();
        assertThat(shipment.getDispatchedAt()).isNotNull();
        assertThat(orderItem.getItemStatus()).isEqualTo(OrderItemStatus.DISPATCHED);
        verify(orderItemRepository).save(orderItem);
        verify(orderStatusService).recalculateAndSave(100L);
    }

    @Test
    @DisplayName("Handover of UNASSIGNED shipment throws BadRequestException")
    void handoverShipment_whenUnassigned_throwsBadRequest() {
        Shipment shipment = new Shipment("SHP-001", order, seller);
        shipment.setId(777L);
        shipment.setDeliveryStatus(DeliveryStatus.UNASSIGNED);

        when(shipmentRepository.findById(777L)).thenReturn(Optional.of(shipment));

        ShipmentHandoverRequest request = new ShipmentHandoverRequest("HO-99", "Manifest");

        assertThatThrownBy(() -> sellerFulfilmentService.handoverShipment(10L, 777L, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Handover is allowed only when shipment status is ASSIGNED");
    }

    @Test
    @DisplayName("Handover of another seller's shipment throws ResourceNotFoundException")
    void handoverShipment_unauthorizedSeller_throwsResourceNotFound() {
        Shipment shipment = new Shipment("SHP-001", order, otherSeller);
        shipment.setId(777L);

        when(shipmentRepository.findById(777L)).thenReturn(Optional.of(shipment));

        ShipmentHandoverRequest request = new ShipmentHandoverRequest("HO-99", "Manifest");

        assertThatThrownBy(() -> sellerFulfilmentService.handoverShipment(10L, 777L, request))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Shipment not found");
    }
}
