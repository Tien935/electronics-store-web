package com.jvnc.inventory.dao;

import com.jvnc.inventory.model.StockReservation;

import java.util.List;
import java.util.Optional;

public interface StockReservationDao {

    List<StockReservation> findByOrderId(Long orderId);

    Optional<StockReservation> findByOrderIdAndProductId(
            Long orderId,
            Long productId
    );

    int insert(Long orderId, Long productId, int quantity);

    int updateStatus(
            Long orderId,
            Long productId,
            String expectedStatus,
            String newStatus
    );
}