package com.team5.onlineshopping.seller.dto;

import com.team5.onlineshopping.common.enums.DeliveryStatus;

import java.time.Instant;
import java.util.List;

public class ShipmentResponse {

    private Long shipmentId;
    private String shipmentNumber;
    private Long orderId;
    private Long sellerId;
    private Long deliveryAgentId;
    private DeliveryStatus deliveryStatus;
    private String trackingNumber;
    private String notes;
    private Instant dispatchedAt;
    private Instant deliveredAt;
    private List<Long> orderItemIds;

    public ShipmentResponse() {
    }

    public ShipmentResponse(Long shipmentId, String shipmentNumber, Long orderId,
                            Long sellerId, Long deliveryAgentId, DeliveryStatus deliveryStatus,
                            String trackingNumber, String notes, Instant dispatchedAt,
                            Instant deliveredAt, List<Long> orderItemIds) {
        this.shipmentId = shipmentId;
        this.shipmentNumber = shipmentNumber;
        this.orderId = orderId;
        this.sellerId = sellerId;
        this.deliveryAgentId = deliveryAgentId;
        this.deliveryStatus = deliveryStatus;
        this.trackingNumber = trackingNumber;
        this.notes = notes;
        this.dispatchedAt = dispatchedAt;
        this.deliveredAt = deliveredAt;
        this.orderItemIds = orderItemIds;
    }

    public Long getShipmentId() {
        return shipmentId;
    }

    public void setShipmentId(Long shipmentId) {
        this.shipmentId = shipmentId;
    }

    public String getShipmentNumber() {
        return shipmentNumber;
    }

    public void setShipmentNumber(String shipmentNumber) {
        this.shipmentNumber = shipmentNumber;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public Long getSellerId() {
        return sellerId;
    }

    public void setSellerId(Long sellerId) {
        this.sellerId = sellerId;
    }

    public Long getDeliveryAgentId() {
        return deliveryAgentId;
    }

    public void setDeliveryAgentId(Long deliveryAgentId) {
        this.deliveryAgentId = deliveryAgentId;
    }

    public DeliveryStatus getDeliveryStatus() {
        return deliveryStatus;
    }

    public void setDeliveryStatus(DeliveryStatus deliveryStatus) {
        this.deliveryStatus = deliveryStatus;
    }

    public String getTrackingNumber() {
        return trackingNumber;
    }

    public void setTrackingNumber(String trackingNumber) {
        this.trackingNumber = trackingNumber;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public void setDispatchedAt(Instant dispatchedAt) {
        this.dispatchedAt = dispatchedAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public void setDeliveredAt(Instant deliveredAt) {
        this.deliveredAt = deliveredAt;
    }

    public List<Long> getOrderItemIds() {
        return orderItemIds;
    }

    public void setOrderItemIds(List<Long> orderItemIds) {
        this.orderItemIds = orderItemIds;
    }
}

