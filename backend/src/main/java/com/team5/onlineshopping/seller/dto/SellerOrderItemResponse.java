package com.team5.onlineshopping.seller.dto;

import com.team5.onlineshopping.common.enums.OrderItemStatus;

import java.math.BigDecimal;
import java.time.Instant;

public class SellerOrderItemResponse {

    private Long orderItemId;
    private Long orderId;
    private String orderNumber;
    private Long productId;
    private String productName;
    private Integer quantity;
    private BigDecimal unitPrice;
    private BigDecimal allocatedDiscount;
    private BigDecimal netPaidAmount;
    private OrderItemStatus itemStatus;
    private Instant deliveredAt;
    private Instant createdAt;

    public SellerOrderItemResponse() {
    }

    public SellerOrderItemResponse(Long orderItemId, Long orderId, String orderNumber,
                                   Long productId, String productName, Integer quantity,
                                   BigDecimal unitPrice, BigDecimal allocatedDiscount,
                                   BigDecimal netPaidAmount, OrderItemStatus itemStatus,
                                   Instant deliveredAt, Instant createdAt) {
        this.orderItemId = orderItemId;
        this.orderId = orderId;
        this.orderNumber = orderNumber;
        this.productId = productId;
        this.productName = productName;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.allocatedDiscount = allocatedDiscount;
        this.netPaidAmount = netPaidAmount;
        this.itemStatus = itemStatus;
        this.deliveredAt = deliveredAt;
        this.createdAt = createdAt;
    }

    public Long getOrderItemId() {
        return orderItemId;
    }

    public void setOrderItemId(Long orderItemId) {
        this.orderItemId = orderItemId;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public String getOrderNumber() {
        return orderNumber;
    }

    public void setOrderNumber(String orderNumber) {
        this.orderNumber = orderNumber;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public String getProductName() {
        return productName;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public void setUnitPrice(BigDecimal unitPrice) {
        this.unitPrice = unitPrice;
    }

    public BigDecimal getAllocatedDiscount() {
        return allocatedDiscount;
    }

    public void setAllocatedDiscount(BigDecimal allocatedDiscount) {
        this.allocatedDiscount = allocatedDiscount;
    }

    public BigDecimal getNetPaidAmount() {
        return netPaidAmount;
    }

    public void setNetPaidAmount(BigDecimal netPaidAmount) {
        this.netPaidAmount = netPaidAmount;
    }

    public OrderItemStatus getItemStatus() {
        return itemStatus;
    }

    public void setItemStatus(OrderItemStatus itemStatus) {
        this.itemStatus = itemStatus;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public void setDeliveredAt(Instant deliveredAt) {
        this.deliveredAt = deliveredAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}

