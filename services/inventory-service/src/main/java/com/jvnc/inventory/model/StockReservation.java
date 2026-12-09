package com.jvnc.inventory.model;

public record StockReservation(
        Long id,
        Long orderId,
        Long productId,
        int quantity,
        String status
) {
}