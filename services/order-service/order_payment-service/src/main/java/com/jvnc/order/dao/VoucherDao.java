package com.jvnc.order.dao;

import com.jvnc.order.model.Voucher;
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
public class VoucherDao {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<Voucher> ROW_MAPPER = (rs, rowNum) -> {
        Voucher v = new Voucher();
        v.setId(rs.getLong("id"));
        v.setCode(rs.getString("code"));
        v.setTitle(rs.getString("title"));
        v.setDiscountType(rs.getString("discount_type"));
        v.setDiscountValue(rs.getBigDecimal("discount_value"));
        v.setMinOrderAmount(rs.getBigDecimal("min_order_amount"));
        v.setMaxDiscountAmount(rs.getBigDecimal("max_discount_amount"));
        v.setUsageLimit(rs.getInt("usage_limit"));
        v.setUsedCount(rs.getInt("used_count"));
        Timestamp startTs = rs.getTimestamp("start_date");
        v.setStartDate(startTs != null ? startTs.toLocalDateTime() : null);
        Timestamp endTs = rs.getTimestamp("end_date");
        v.setEndDate(endTs != null ? endTs.toLocalDateTime() : null);
        v.setStatus(rs.getString("status"));
        v.setFirstOrderOnly(rs.getBoolean("first_order_only"));
        Timestamp createdTs = rs.getTimestamp("created_at");
        v.setCreatedAt(createdTs != null ? createdTs.toLocalDateTime() : null);
        return v;
    };

    public VoucherDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Voucher> findAllActive() {
        String sql = """
                SELECT * FROM vouchers
                WHERE status = 'ACTIVE' AND start_date <= NOW() AND end_date >= NOW() AND used_count < usage_limit
                ORDER BY id DESC
                """;
        return jdbcTemplate.query(sql, ROW_MAPPER);
    }

    public List<Voucher> findAll() {
        return jdbcTemplate.query("SELECT * FROM vouchers ORDER BY id DESC", ROW_MAPPER);
    }

    public Optional<Voucher> findByCode(String code) {
        List<Voucher> list = jdbcTemplate.query(
                "SELECT * FROM vouchers WHERE code = ?",
                ROW_MAPPER,
                code
        );
        return list.stream().findFirst();
    }

    public Optional<Voucher> findById(Long id) {
        List<Voucher> list = jdbcTemplate.query(
                "SELECT * FROM vouchers WHERE id = ?",
                ROW_MAPPER,
                id
        );
        return list.stream().findFirst();
    }

    public Long insert(Voucher voucher) {
        String sql = """
                INSERT INTO vouchers (code, title, discount_type, discount_value, min_order_amount,
                    max_discount_amount, usage_limit, used_count, start_date, end_date, status, first_order_only)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?)
                """;
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, voucher.getCode());
            ps.setString(2, voucher.getTitle());
            ps.setString(3, voucher.getDiscountType());
            ps.setBigDecimal(4, voucher.getDiscountValue());
            ps.setBigDecimal(5, voucher.getMinOrderAmount());
            ps.setBigDecimal(6, voucher.getMaxDiscountAmount());
            ps.setInt(7, voucher.getUsageLimit());
            ps.setTimestamp(8, Timestamp.valueOf(voucher.getStartDate()));
            ps.setTimestamp(9, Timestamp.valueOf(voucher.getEndDate()));
            ps.setString(10, voucher.getStatus());
            ps.setBoolean(11, voucher.isFirstOrderOnly());
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    public int update(Long id, Voucher voucher) {
        String sql = """
                UPDATE vouchers
                SET code = ?, title = ?, discount_type = ?, discount_value = ?, min_order_amount = ?,
                    max_discount_amount = ?, usage_limit = ?, start_date = ?, end_date = ?, status = ?, first_order_only = ?
                WHERE id = ?
                """;
        return jdbcTemplate.update(sql,
                voucher.getCode(),
                voucher.getTitle(),
                voucher.getDiscountType(),
                voucher.getDiscountValue(),
                voucher.getMinOrderAmount(),
                voucher.getMaxDiscountAmount(),
                voucher.getUsageLimit(),
                Timestamp.valueOf(voucher.getStartDate()),
                Timestamp.valueOf(voucher.getEndDate()),
                voucher.getStatus(),
                voucher.isFirstOrderOnly(),
                id);
    }

    public int incrementUsedCountIfAvailable(String code) {
        String sql = """
                UPDATE vouchers
                SET used_count = used_count + 1
                WHERE code = ? AND status = 'ACTIVE' AND used_count < usage_limit
                """;
        return jdbcTemplate.update(sql, code);
    }

    public int decrementUsedCount(String code) {
        String sql = """
                UPDATE vouchers
                SET used_count = CASE WHEN used_count > 0 THEN used_count - 1 ELSE 0 END
                WHERE code = ?
                """;
        return jdbcTemplate.update(sql, code);
    }

    public int deleteById(Long id) {
        return jdbcTemplate.update("DELETE FROM vouchers WHERE id = ?", id);
    }
}
