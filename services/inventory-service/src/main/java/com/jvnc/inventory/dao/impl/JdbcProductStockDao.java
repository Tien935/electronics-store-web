package com.jvnc.inventory.dao.impl;

import com.jvnc.inventory.dao.ProductStockDao;
import com.jvnc.inventory.model.ProductStock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.List;

@Repository
public class JdbcProductStockDao implements ProductStockDao {

    private final JdbcTemplate jdbcTemplate;

    public JdbcProductStockDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private final RowMapper<ProductStock> stockRowMapper = (rs, rowNum) -> {
        ProductStock stock = new ProductStock();
        stock.setProductId(rs.getLong("product_id"));
        stock.setQuantityOnHand(rs.getInt("quantity_on_hand"));
        stock.setReservedQuantity(rs.getInt("reserved_quantity"));
        stock.setUpdatedAt(rs.getTimestamp("updated_at").toLocalDateTime());
        return stock;
    };

    @Override
    public List<ProductStock> findAll() {
        String sql = """
            SELECT product_id, quantity_on_hand,
                   reserved_quantity, updated_at
            FROM product_stocks
            ORDER BY product_id
            """;

        return jdbcTemplate.query(sql, stockRowMapper);
    }

    @Override
    public Optional<ProductStock> findByProductId(Long productId) {
        String sql = """
                SELECT product_id, quantity_on_hand,
                       reserved_quantity, updated_at
                FROM product_stocks
                WHERE product_id = ?
                """;

        return jdbcTemplate.query(sql, stockRowMapper, productId)
                .stream()
                .findFirst();
    }

    @Override
    public int insert(ProductStock stock) {
        String sql = """
                INSERT INTO product_stocks
                    (product_id, quantity_on_hand, reserved_quantity)
                VALUES (?, ?, ?)
                """;

        return jdbcTemplate.update(
                sql,
                stock.getProductId(),
                stock.getQuantityOnHand(),
                stock.getReservedQuantity()
        );
    }

    @Override
    public int adjustQuantityOnHand(Long productId, int change) {
        String sql = """
                UPDATE product_stocks
                SET quantity_on_hand = quantity_on_hand + ?
                WHERE product_id = ?
                  AND quantity_on_hand + ?
                      BETWEEN reserved_quantity AND 2147483647
                """;

        return jdbcTemplate.update(sql, change, productId, change);
    }
    @Override
    public int reserve(Long productId, int quantity) {
        String sql = """
            UPDATE product_stocks
            SET reserved_quantity = reserved_quantity + ?
            WHERE product_id = ?
              AND quantity_on_hand - reserved_quantity >= ?
            """;

        return jdbcTemplate.update(sql, quantity, productId, quantity);
    }

    @Override
    public int release(Long productId, int quantity) {
        String sql = """
            UPDATE product_stocks
            SET reserved_quantity = reserved_quantity - ?
            WHERE product_id = ?
              AND reserved_quantity >= ?
            """;

        return jdbcTemplate.update(sql, quantity, productId, quantity);
    }

    @Override
    public int commit(Long productId, int quantity) {
        String sql = """
            UPDATE product_stocks
            SET quantity_on_hand = quantity_on_hand - ?,
                reserved_quantity = reserved_quantity - ?
            WHERE product_id = ?
              AND reserved_quantity >= ?
              AND quantity_on_hand >= ?
            """;

        return jdbcTemplate.update(
                sql,
                quantity,
                quantity,
                productId,
                quantity,
                quantity
        );
    }
}