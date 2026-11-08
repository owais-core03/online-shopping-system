package com.team5.onlineshopping.seller.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public class SellerItemPackRequest {

    @DecimalMin(value = "0.01", message = "Package weight must be greater than zero")
    private BigDecimal packageWeightKg;

    @Size(max = 255, message = "Packaging notes cannot exceed 255 characters")
    private String packagingNotes;

    public SellerItemPackRequest() {
    }

    public SellerItemPackRequest(BigDecimal packageWeightKg, String packagingNotes) {
        this.packageWeightKg = packageWeightKg;
        this.packagingNotes = packagingNotes;
    }

    public BigDecimal getPackageWeightKg() {
        return packageWeightKg;
    }

    public void setPackageWeightKg(BigDecimal packageWeightKg) {
        this.packageWeightKg = packageWeightKg;
    }

    public String getPackagingNotes() {
        return packagingNotes;
    }

    public void setPackagingNotes(String packagingNotes) {
        this.packagingNotes = packagingNotes;
    }
}

