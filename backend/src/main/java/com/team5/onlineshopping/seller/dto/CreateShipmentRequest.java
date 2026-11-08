package com.team5.onlineshopping.seller.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public class CreateShipmentRequest {

    @NotNull(message = "Order ID is required")
    private Long orderId;

    @NotEmpty(message = "Shipment must contain at least one order item ID")
    private List<Long> orderItemIds;

    public CreateShipmentRequest() {
    }

    public CreateShipmentRequest(Long orderId, List<Long> orderItemIds) {
        this.orderId = orderId;
        this.orderItemIds = orderItemIds;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public List<Long> getOrderItemIds() {
        return orderItemIds;
    }

    public void setOrderItemIds(List<Long> orderItemIds) {
        this.orderItemIds = orderItemIds;
    }
}

