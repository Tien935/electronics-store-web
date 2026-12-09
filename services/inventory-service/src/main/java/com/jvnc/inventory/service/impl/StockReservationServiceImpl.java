package com.jvnc.inventory.service.impl;

import com.jvnc.inventory.dao.ProductStockDao;
import com.jvnc.inventory.dao.StockReservationDao;
import com.jvnc.inventory.dto.request.ReserveItemRequest;
import com.jvnc.inventory.model.StockReservation;
import com.jvnc.inventory.service.StockReservationService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class StockReservationServiceImpl implements StockReservationService {

    private final ProductStockDao stockDao;
    private final StockReservationDao reservationDao;

    public StockReservationServiceImpl(
            ProductStockDao stockDao,
            StockReservationDao reservationDao
    ) {
        this.stockDao = stockDao;
        this.reservationDao = reservationDao;
    }

    @Override
    @Transactional
    public void reserve(Long orderId, List<ReserveItemRequest> items) {
        validateOrderId(orderId);

        if (items == null || items.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Đơn hàng phải có ít nhất một sản phẩm"
            );
        }

        Map<Long, Integer> requested = new HashMap<>();

        for (ReserveItemRequest item : items) {
            if (item == null
                    || item.productId() == null
                    || item.productId() <= 0
                    || item.quantity() <= 0) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "ID sản phẩm và số lượng phải lớn hơn 0"
                );
            }

            if (requested.putIfAbsent(
                    item.productId(),
                    item.quantity()
            ) != null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Một sản phẩm chỉ được xuất hiện một lần trong yêu cầu"
                );
            }
        }

        List<StockReservation> existing =
                reservationDao.findByOrderId(orderId);

        if (!existing.isEmpty()) {
            boolean sameReservation =
                    existing.size() == requested.size()
                            && existing.stream().allMatch(reservation ->
                            reservation.status().equals("RESERVED")
                                    && requested.get(reservation.productId()) != null
                                    && requested.get(reservation.productId())
                                    == reservation.quantity()
                    );

            if (sameReservation) {
                return; // Gửi lại cùng yêu cầu: không giữ hàng lần thứ hai.
            }

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Đơn hàng đã có lịch sử giữ hàng khác"
            );
        }

        // Cùng thứ tự productId để giảm nguy cơ deadlock giữa các đơn.
        for (Long productId : requested.keySet().stream().sorted().toList()) {
            int quantity = requested.get(productId);

            reservationDao.insert(orderId, productId, quantity);

            int updatedRows = stockDao.reserve(productId, quantity);
            if (updatedRows != 1) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Không đủ hàng hoặc chưa có tồn kho cho sản phẩm ID="
                                + productId
                );
            }
        }
    }

    @Override
    @Transactional
    public void release(Long orderId) {
        finishReservation(orderId, "RELEASED");
    }

    @Override
    @Transactional
    public void commit(Long orderId) {
        finishReservation(orderId, "COMMITTED");
    }

    private void finishReservation(Long orderId, String targetStatus) {
        validateOrderId(orderId);

        List<StockReservation> reservations =
                reservationDao.findByOrderId(orderId);

        if (reservations.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Đơn hàng chưa có hàng được giữ"
            );
        }

        boolean alreadyCompleted = reservations.stream()
                .allMatch(item -> item.status().equals(targetStatus));

        if (alreadyCompleted) {
            return; // Gửi lại cùng thao tác: không thay đổi tồn kho.
        }

        boolean allReserved = reservations.stream()
                .allMatch(item -> item.status().equals("RESERVED"));

        if (!allReserved) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Không thể thay đổi trạng thái giữ hàng của đơn này"
            );
        }

        for (StockReservation item : reservations) {
            int changedStatus = reservationDao.updateStatus(
                    orderId,
                    item.productId(),
                    "RESERVED",
                    targetStatus
            );

            if (changedStatus != 1) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Trạng thái giữ hàng vừa bị thay đổi"
                );
            }

            int changedStock = targetStatus.equals("RELEASED")
                    ? stockDao.release(item.productId(), item.quantity())
                    : stockDao.commit(item.productId(), item.quantity());

            if (changedStock != 1) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Không thể cập nhật tồn kho sản phẩm ID="
                                + item.productId()
                );
            }
        }
    }

    private void validateOrderId(Long orderId) {
        if (orderId == null || orderId <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "ID đơn hàng phải là số nguyên dương"
            );
        }
    }
}