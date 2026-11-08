package com.team5.onlineshopping.inventory.service;

import com.team5.onlineshopping.inventory.dto.StockAvailabilityResponse;
import com.team5.onlineshopping.inventory.dto.StockReservationRequest;
import com.team5.onlineshopping.inventory.dto.StockReservationResult;
import com.team5.onlineshopping.inventory.dto.StockRestorationRequest;

/**
 * Shared interface for Inventory management and stock reservation contract.
 * <p>
 * Per Team 5 V2.0 Shared Architecture:
 * - Owned / implemented by Rashika (Member 2).
 * - Contract defined here so Member 1's checkout/order services can compile and bind to it cleanly.
 * - Manages available_stock and reserved_stock arithmetic:
 *   - On reservation: available decreases, reserved increases.
 *   - On payment commit: reserved decreases, stock decrement committed.
 *   - On expiry/release: reserved decreases, available increases.
 *   - On committed stock restoration: available increases.
 */
public interface InventoryService {

    /**
     * Checks current available and reserved stock for a product.
     *
     * @param productId ID of product
     * @param quantity  requested quantity
     * @return StockAvailabilityResponse
     */
    StockAvailabilityResponse checkAvailability(Long productId, int quantity);

    /**
     * Reserves stock for items in checkout.
     *
     * @param request reservation request with checkoutReference and items
     * @return StockReservationResult
     */
    StockReservationResult reserveStock(StockReservationRequest request);

    /**
     * Confirms and commits stock reservation upon successful payment.
     *
     * @param checkoutReference unique checkout reference
     */
    void confirmReservation(String checkoutReference);

    /**
     * Releases an active stock reservation (e.g. user cancels checkout or payment fails).
     *
     * @param checkoutReference unique checkout reference
     */
    void releaseReservation(String checkoutReference);

    /**
     * Restores previously committed stock to the available pool when an OrderItem
     * is rejected by a seller or cancelled after payment capture and reservation commitment.
     * <p>
     * Distinct from {@link #releaseReservation(String)}, which operates on uncommitted active checkout reservations.
     *
     * @param request the stock restoration request containing product, quantity, order-item reference, reason, and idempotency key
     */
    void restoreCommittedStock(StockRestorationRequest request);

    /**
     * Background/scheduled task to expire stale reservations exceeding TTL.
     */
    void expireStaleReservations();
}
