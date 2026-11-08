package com.team5.onlineshopping.seller.controller;

import com.team5.onlineshopping.common.dto.ApiResponse;
import com.team5.onlineshopping.common.enums.OrderItemStatus;
import com.team5.onlineshopping.security.CustomUserDetails;
import com.team5.onlineshopping.seller.dto.CreateShipmentRequest;
import com.team5.onlineshopping.seller.dto.SellerItemDecisionRequest;
import com.team5.onlineshopping.seller.dto.SellerItemPackRequest;
import com.team5.onlineshopping.seller.dto.SellerOrderItemResponse;
import com.team5.onlineshopping.seller.dto.ShipmentHandoverRequest;
import com.team5.onlineshopping.seller.dto.ShipmentResponse;
import com.team5.onlineshopping.seller.service.SellerFulfilmentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/seller")
@PreAuthorize("hasRole('SELLER')")
public class SellerOrderController {

    private final SellerFulfilmentService sellerFulfilmentService;

    public SellerOrderController(SellerFulfilmentService sellerFulfilmentService) {
        this.sellerFulfilmentService = sellerFulfilmentService;
    }

    /**
     * Lists order items for the authenticated seller, optionally filtered by itemStatus.
     */
    @GetMapping("/order-items")
    public ResponseEntity<ApiResponse<List<SellerOrderItemResponse>>> getSellerOrderItems(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(required = false) OrderItemStatus status) {
        List<SellerOrderItemResponse> items = sellerFulfilmentService.getSellerOrderItems(userDetails.getId(), status);
        return ResponseEntity.ok(ApiResponse.success("Seller order items retrieved successfully", items));
    }

    /**
     * Accepts or rejects an order item in PENDING_SELLER_ACCEPTANCE status.
     * Acceptance requires parent order paymentStatus == CAPTURED.
     */
    @PatchMapping("/order-items/{id}/decision")
    public ResponseEntity<ApiResponse<SellerOrderItemResponse>> decideOrderItem(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody SellerItemDecisionRequest request) {
        SellerOrderItemResponse response = sellerFulfilmentService.decideOrderItem(userDetails.getId(), id, request);
        return ResponseEntity.ok(ApiResponse.success("Order item decision recorded successfully", response));
    }

    /**
     * Marks an order item as PACKED. Allowed only from PROCESSING status.
     */
    @PatchMapping("/order-items/{id}/pack")
    public ResponseEntity<ApiResponse<SellerOrderItemResponse>> packOrderItem(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody(required = false) SellerItemPackRequest request) {
        SellerOrderItemResponse response = sellerFulfilmentService.packOrderItem(userDetails.getId(), id, request);
        return ResponseEntity.ok(ApiResponse.success("Order item marked as PACKED successfully", response));
    }

    /**
     * Creates a shipment package from seller's PACKED order items belonging to the same order.
     */
    @PostMapping("/shipments")
    public ResponseEntity<ApiResponse<ShipmentResponse>> createShipment(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody CreateShipmentRequest request) {
        ShipmentResponse response = sellerFulfilmentService.createShipment(userDetails.getId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Shipment package created successfully", response));
    }

    /**
     * Hands over an ASSIGNED shipment to courier, moving shipment to PICKED_UP and items to DISPATCHED.
     */
    @PostMapping("/shipments/{id}/handover")
    public ResponseEntity<ApiResponse<ShipmentResponse>> handoverShipment(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ShipmentHandoverRequest request) {
        ShipmentResponse response = sellerFulfilmentService.handoverShipment(userDetails.getId(), id, request);
        return ResponseEntity.ok(ApiResponse.success("Shipment package handed over successfully", response));
    }
}

