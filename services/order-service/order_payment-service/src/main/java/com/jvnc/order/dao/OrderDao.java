package com.jvnc.order.dao;

import com.jvnc.order.model.Order;
import com.jvnc.order.model.OrderItem;
import com.jvnc.order.model.OrderStatusHistory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
public class OrderDao {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<Order> ORDER_MAPPER = (rs, rowNum) -> {
        Order o = new Order();
        o.setId(rs.getLong("id"));
        o.setOrderCode(rs.getString("order_code"));
        o.setUserId(rs.getLong("user_id"));
        o.setCustomerName(rs.getString("customer_name"));
        o.setCustomerPhone(rs.getString("customer_phone"));
        o.setCustomerEmail(rs.getString("customer_email"));
        o.setShippingAddress(rs.getString("shipping_address"));
        o.setStatus(rs.getString("status"));
        o.setPaymentMethod(rs.getString("payment_method"));
        o.setPaymentStatus(rs.getString("payment_status"));
        o.setVoucherCode(rs.getString("voucher_code"));
        o.setTotalAmount(rs.getBigDecimal("total_amount"));
        o.setDiscountAmount(rs.getBigDecimal("discount_amount"));
        o.setFinalAmount(rs.getBigDecimal("final_amount"));
        o.setNote(rs.getString("note"));
        Timestamp createdTs = rs.getTimestamp("created_at");
        o.setCreatedAt(createdTs != null ? createdTs.toLocalDateTime() : null);
        Timestamp updatedTs = rs.getTimestamp("updated_at");
        o.setUpdatedAt(updatedTs != null ? updatedTs.toLocalDateTime() : null);
        return o;
    };

    private static final RowMapper<OrderItem> ITEM_MAPPER = (rs, rowNum) -> {
        OrderItem item = new OrderItem();
        item.setId(rs.getLong("id"));
        item.setOrderId(rs.getLong("order_id"));
        item.setProductId(rs.getLong("product_id"));
        item.setProductCode(rs.getString("product_code"));
        item.setSku(rs.getString("sku"));
        item.setProductName(rs.getString("product_name"));
        item.setProductImage(rs.getString("product_image"));
        item.setVariantName(rs.getString("variant_name"));
        item.setImei(rs.getString("imei"));
        item.setUnitPrice(rs.getBigDecimal("unit_price"));
        item.setQuantity(rs.getInt("quantity"));
        item.setTotalPrice(rs.getBigDecimal("total_price"));
        return item;
    };

    private static final RowMapper<OrderStatusHistory> HISTORY_MAPPER = (rs, rowNum) -> {
        OrderStatusHistory h = new OrderStatusHistory();
        h.setId(rs.getLong("id"));
        h.setOrderId(rs.getLong("order_id"));
        h.setPreviousStatus(rs.getString("previous_status"));
        h.setCurrentStatus(rs.getString("current_status"));
        h.setActionEvent(rs.getString("action_event"));
        h.setReason(rs.getString("reason"));
        h.setChangedBy(rs.getString("changed_by"));
        Timestamp createdTs = rs.getTimestamp("created_at");
        h.setCreatedAt(createdTs != null ? createdTs.toLocalDateTime() : null);
        return h;
    };

    public OrderDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Long insertOrder(Order order) {
        String sql = """
                INSERT INTO orders (order_code, user_id, customer_name, customer_phone, customer_email,
                    shipping_address, status, payment_method, payment_status, voucher_code,
                    total_amount, discount_amount, final_amount, note)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, order.getOrderCode());
            ps.setLong(2, order.getUserId());
            ps.setString(3, order.getCustomerName());
            ps.setString(4, order.getCustomerPhone());
            ps.setString(5, order.getCustomerEmail());
            ps.setString(6, order.getShippingAddress());
            ps.setString(7, order.getStatus());
            ps.setString(8, order.getPaymentMethod());
            ps.setString(9, order.getPaymentStatus());
            ps.setString(10, order.getVoucherCode());
            ps.setBigDecimal(11, order.getTotalAmount());
            ps.setBigDecimal(12, order.getDiscountAmount());
            ps.setBigDecimal(13, order.getFinalAmount());
            ps.setString(14, order.getNote());
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    public void insertOrderItem(OrderItem item) {
        String sql = """
                INSERT INTO order_items (order_id, product_id, product_code, sku, product_name,
                    product_image, variant_name, imei, unit_price, quantity, total_price)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        jdbcTemplate.update(sql,
                item.getOrderId(),
                item.getProductId(),
                item.getProductCode(),
                item.getSku(),
                item.getProductName(),
                item.getProductImage(),
                item.getVariantName(),
                item.getImei(),
                item.getUnitPrice(),
                item.getQuantity(),
                item.getTotalPrice());
    }

    public void insertStatusHistory(Long orderId, String previousStatus, String currentStatus,
                                    String actionEvent, String reason, String changedBy) {
        String sql = """
                INSERT INTO order_status_history (order_id, previous_status, current_status, action_event, reason, changed_by)
                VALUES (?, ?, ?, ?, ?, ?)
                """;
        jdbcTemplate.update(sql, orderId, previousStatus, currentStatus, actionEvent, reason, changedBy);
    }

    public Optional<Order> findById(Long id) {
        List<Order> list = jdbcTemplate.query("SELECT * FROM orders WHERE id = ?", ORDER_MAPPER, id);
        return list.stream().findFirst();
    }

    public Optional<Order> findByOrderCode(String orderCode) {
        List<Order> list = jdbcTemplate.query("SELECT * FROM orders WHERE order_code = ?", ORDER_MAPPER, orderCode);
        return list.stream().findFirst();
    }

    public List<Order> findByUserId(Long userId) {
        return jdbcTemplate.query("SELECT * FROM orders WHERE user_id = ? ORDER BY created_at DESC", ORDER_MAPPER, userId);
    }

    public List<Order> findAll(String status, String keyword) {
        StringBuilder sql = new StringBuilder("SELECT * FROM orders WHERE 1=1");
        if (status != null && !status.isBlank()) {
            sql.append(" AND status = ?");
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (order_code LIKE ? OR customer_phone LIKE ? OR customer_name LIKE ?)");
        }
        sql.append(" ORDER BY created_at DESC");

        if ((status == null || status.isBlank()) && (keyword == null || keyword.isBlank())) {
            return jdbcTemplate.query(sql.toString(), ORDER_MAPPER);
        }
        if (status != null && !status.isBlank() && (keyword == null || keyword.isBlank())) {
            return jdbcTemplate.query(sql.toString(), ORDER_MAPPER, status.trim().toUpperCase());
        }
        String kw = "%" + keyword.trim() + "%";
        if (status == null || status.isBlank()) {
            return jdbcTemplate.query(sql.toString(), ORDER_MAPPER, kw, kw, kw);
        }
        return jdbcTemplate.query(sql.toString(), ORDER_MAPPER, status.trim().toUpperCase(), kw, kw, kw);
    }

    public int countActiveOrdersByUserId(Long userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE user_id = ? AND status <> 'CANCELLED'",
                Integer.class,
                userId
        );
        return count != null ? count : 0;
    }

    public int countActiveOrdersByUserIdAndVoucherCode(Long userId, String voucherCode) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE user_id = ? AND voucher_code = ? AND status <> 'CANCELLED'",
                Integer.class,
                userId,
                voucherCode
        );
        return count != null ? count : 0;
    }

    public List<OrderItem> findItemsByOrderId(Long orderId) {
        return jdbcTemplate.query("SELECT * FROM order_items WHERE order_id = ? ORDER BY id ASC", ITEM_MAPPER, orderId);
    }

    public List<OrderStatusHistory> findHistoryByOrderId(Long orderId) {
        return jdbcTemplate.query("SELECT * FROM order_status_history WHERE order_id = ? ORDER BY id ASC", HISTORY_MAPPER, orderId);
    }

    public void updateOrderStatus(Long orderId, String newStatus) {
        jdbcTemplate.update("UPDATE orders SET status = ? WHERE id = ?", newStatus, orderId);
    }

    public void updateOrderPaymentStatus(Long orderId, String paymentStatus) {
        jdbcTemplate.update("UPDATE orders SET payment_status = ? WHERE id = ?", paymentStatus, orderId);
    }

    public void updateItemImei(Long orderId, Long itemId, String imei) {
        jdbcTemplate.update("UPDATE order_items SET imei = ? WHERE id = ? AND order_id = ?", imei, itemId, orderId);
    }
}
