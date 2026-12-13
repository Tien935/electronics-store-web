package com.jvnc.inventory.dao.impl;

import com.jvnc.inventory.dao.StockReservationDao;
import com.jvnc.inventory.model.StockReservation;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

@Repository
public class JdbcStockReservationDao implements StockReservationDao {

    private final JdbcTemplate jdbcTemplate;

    private final RowMapper<StockReservation> rowMapper = (rs, rowNum) ->
            new StockReservation(
                    rs.getLong("id"),
                    rs.getLong("order_id"),
                    rs.getLong("product_id"),
                    rs.getInt("quantity"),
                    rs.getString("status")
            );

    public JdbcStockReservationDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<StockReservation> findByOrderId(Long orderId) {
        String sql = """
                SELECT id, order_id, product_id, quantity, status
                FROM stock_reservations
                WHERE order_id = ?
                ORDER BY product_id
                """;

        return jdbcTemplate.query(sql, rowMapper, orderId);
    }

    @Override
    public Optional<StockReservation> findByOrderIdAndProductId(
            Long orderId,
            Long productId
    ) {
        String sql = """
                SELECT id, order_id, product_id, quantity, status
                FROM stock_reservations
                WHERE order_id = ?
                  AND product_id = ?
                """;

        return jdbcTemplate.query(
                sql,
                rowMapper,
                orderId,
                productId
        ).stream().findFirst();
    }

    @Override
    public int insert(Long orderId, Long productId, int quantity) {
        String sql = """
                INSERT INTO stock_reservations
                    (order_id, product_id, quantity, status)
                SELECT ?, product_id, ?, 'RESERVED'
                FROM product_stocks
                WHERE product_id = ?
                """;

        int inserted = jdbcTemplate.update(
                sql,
                orderId,
                quantity,
                productId
        );
        if (inserted == 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Sản phẩm " + productId + " chưa được khai báo tồn kho"
            );
        }
        return inserted;
    }

    @Override
    public int updateStatus(
            Long orderId,
            Long productId,
            String expectedStatus,
            String newStatus
    ) {
        String sql = """
                UPDATE stock_reservations
                SET status = ?
                WHERE order_id = ?
                  AND product_id = ?
                  AND status = ?
                """;

        return jdbcTemplate.update(
                sql,
                newStatus,
                orderId,
                productId,
                expectedStatus
        );
    }
}
