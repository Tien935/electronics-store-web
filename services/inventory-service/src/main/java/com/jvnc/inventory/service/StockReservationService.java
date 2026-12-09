package com.jvnc.inventory.service;

import com.jvnc.inventory.dto.request.ReserveItemRequest;

import java.util.List;

public interface StockReservationService {

    void reserve(Long orderId, List<ReserveItemRequest> items);

    void release(Long orderId);

    void commit(Long orderId);
}