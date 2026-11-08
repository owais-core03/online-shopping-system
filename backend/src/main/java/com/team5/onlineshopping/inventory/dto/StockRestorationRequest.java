package com.team5.onlineshopping.inventory.dto;

/**
 * Request DTO for restoring committed stock to the available inventory pool.
 * <p>
 * Used when an OrderItem is rejected by a seller or cancelled after payment
 * has been captured and stock reservation has been committed.
 * <p>
 * Distinguishable from active reservation release ({@code releaseReservation})
 * which operates on uncommitted reservations during checkout.
 */
public class StockRestorationRequest {

    private Long productId;
    private Integer quantity;
    private Long orderItemId;
    private String reason;
    private String idempotencyKey;

    public StockRestorationRequest() {
    }

    public StockRestorationRequest(Long productId, Integer quantity, Long orderItemId,
                                   String reason, String idempotencyKey) {
        this.productId = productId;
        this.quantity = quantity;
        this.orderItemId = orderItemId;
        this.reason = reason;
        this.idempotencyKey = idempotencyKey;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public Long getOrderItemId() {
        return orderItemId;
    }

    public void setOrderItemId(Long orderItemId) {
        this.orderItemId = orderItemId;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    /**
     * Alias for idempotencyKey representing unique stock-movement reference.
     */
    public String getStockMovementReference() {
        return idempotencyKey;
    }

    public void setStockMovementReference(String stockMovementReference) {
        this.idempotencyKey = stockMovementReference;
    }
}

