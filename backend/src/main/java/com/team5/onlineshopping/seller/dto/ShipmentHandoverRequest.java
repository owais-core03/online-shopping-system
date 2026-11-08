package com.team5.onlineshopping.seller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class ShipmentHandoverRequest {

    @NotBlank(message = "Handover reference is required")
    private String handoverReference;

    @Size(max = 255, message = "Handover notes cannot exceed 255 characters")
    private String notes;

    public ShipmentHandoverRequest() {
    }

    public ShipmentHandoverRequest(String handoverReference, String notes) {
        this.handoverReference = handoverReference;
        this.notes = notes;
    }

    public String getHandoverReference() {
        return handoverReference;
    }

    public void setHandoverReference(String handoverReference) {
        this.handoverReference = handoverReference;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }
}

