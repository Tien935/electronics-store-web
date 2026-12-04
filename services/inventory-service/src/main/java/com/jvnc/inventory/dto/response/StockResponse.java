package com.jvnc.inventory.dto.response;

import com.jvnc.inventory.model.ProductStock;

import java.time.LocalDateTime;

public record StockResponse(
        Long productId,
        int quantityOnHand,
        int reservedQuantity,
        int availableQuantity,
        LocalDateTime updatedAt
) {
    public static StockResponse from(ProductStock stock) {
        return new StockResponse(
                stock.getProductId(),
                stock.getQuantityOnHand(),
                stock.getReservedQuantity(),
                stock.getQuantityOnHand() - stock.getReservedQuantity(),
                stock.getUpdatedAt()
        );
    }
}