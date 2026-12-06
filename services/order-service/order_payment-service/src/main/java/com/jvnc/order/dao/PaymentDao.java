package com.jvnc.order.dao;

import com.jvnc.order.model.Payment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class PaymentDao {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<Payment> ROW_MAPPER = (rs, rowNum) -> {
        Payment p = new Payment();
        p.setId(rs.getLong("id"));
        p.setOrderId(rs.getLong("order_id"));
        p.setOrderCode(rs.getString("order_code"));
        p.setPaymentMethod(rs.getString("payment_method"));
        p.setTransactionRef(rs.getString("transaction_ref"));
        p.setAmount(rs.getBigDecimal("amount"));
        p.setStatus(rs.getString("status"));
        p.setPaymentUrl(rs.getString("payment_url"));
        p.setBankCode(rs.getString("bank_code"));
        p.setResponseCode(rs.getString("response_code"));
        p.setRawPayload(rs.getString("raw_payload"));
        Timestamp paidTs = rs.getTimestamp("paid_at");
        p.setPaidAt(paidTs != null ? paidTs.toLocalDateTime() : null);
        Timestamp createdTs = rs.getTimestamp("created_at");
        p.setCreatedAt(createdTs != null ? createdTs.toLocalDateTime() : null);
        Timestamp updatedTs = rs.getTimestamp("updated_at");
        p.setUpdatedAt(updatedTs != null ? updatedTs.toLocalDateTime() : null);
        return p;
    };

    public PaymentDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Long insert(Payment payment) {
        String sql = """
                INSERT INTO payments (order_id, order_code, payment_method, transaction_ref, amount, status, payment_url, bank_code)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, payment.getOrderId());
            ps.setString(2, payment.getOrderCode());
            ps.setString(3, payment.getPaymentMethod());
            ps.setString(4, payment.getTransactionRef());
            ps.setBigDecimal(5, payment.getAmount());
            ps.setString(6, payment.getStatus());
            ps.setString(7, payment.getPaymentUrl());
            ps.setString(8, payment.getBankCode());
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    public Optional<Payment> findByOrderId(Long orderId) {
        List<Payment> list = jdbcTemplate.query(
                "SELECT * FROM payments WHERE order_id = ? ORDER BY id DESC LIMIT 1",
                ROW_MAPPER,
                orderId
        );
        return list.stream().findFirst();
    }

    public Optional<Payment> findByTransactionRef(String transactionRef) {
        List<Payment> list = jdbcTemplate.query(
                "SELECT * FROM payments WHERE transaction_ref = ?",
                ROW_MAPPER,
                transactionRef
        );
        return list.stream().findFirst();
    }

    public void updatePaymentUrl(Long paymentId, String paymentMethod, String transactionRef, String paymentUrl, String bankCode) {
        jdbcTemplate.update(
                "UPDATE payments SET payment_method = ?, transaction_ref = ?, payment_url = ?, bank_code = ? WHERE id = ?",
                paymentMethod, transactionRef, paymentUrl, bankCode, paymentId
        );
    }

    public void markPaid(Long paymentId, String responseCode, String bankCode, String rawPayload) {
        jdbcTemplate.update(
                "UPDATE payments SET status = 'PAID', response_code = ?, bank_code = COALESCE(?, bank_code), raw_payload = ?, paid_at = ? WHERE id = ?",
                responseCode, bankCode, rawPayload, Timestamp.valueOf(LocalDateTime.now()), paymentId
        );
    }

    public void markFailed(Long paymentId, String status, String responseCode, String rawPayload) {
        jdbcTemplate.update(
                "UPDATE payments SET status = ?, response_code = ?, raw_payload = ? WHERE id = ?",
                status, responseCode, rawPayload, paymentId
        );
    }
}
