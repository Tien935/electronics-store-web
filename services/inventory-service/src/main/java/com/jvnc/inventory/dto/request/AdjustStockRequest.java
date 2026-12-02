package com.jvnc.inventory.dto.request;

import jakarta.validation.constraints.NotNull;

public class AdjustStockRequest {

    @NotNull
    private Integer change;

    public Integer getChange() {
        return change;
    }

    public void setChange(Integer change) {
        this.change = change;
    }
}