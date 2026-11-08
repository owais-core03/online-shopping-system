package com.team5.onlineshopping.seller.dto;

import jakarta.validation.constraints.NotBlank;

public class SellerItemDecisionRequest {

    @NotBlank(message = "Decision is required: must be ACCEPT or REJECT")
    private String decision;

    private String rejectionReason;

    public SellerItemDecisionRequest() {
    }

    public SellerItemDecisionRequest(String decision, String rejectionReason) {
        this.decision = decision;
        this.rejectionReason = rejectionReason;
    }

    public String getDecision() {
        return decision;
    }

    public void setDecision(String decision) {
        this.decision = decision;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public void setRejectionReason(String rejectionReason) {
        this.rejectionReason = rejectionReason;
    }
}

