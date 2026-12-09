package com.jvnc.identity.service;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class CustomerAddressService {

    private final JdbcTemplate jdbc;

    public CustomerAddressService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<AddressResponse> findDefault(long userId) {
        String sql = """
                SELECT id, user_id, recipient_name, phone,
                       province_code, province_name,
                       district_code, district_name,
                       ward_code, ward_name, street, is_default
                FROM user_addresses
                WHERE user_id = ?
                ORDER BY is_default DESC, id DESC
                LIMIT 1
                """;

        List<AddressResponse> addresses = jdbc.query(
                sql,
                (rs, rowNum) -> new AddressResponse(
                        rs.getLong("id"),
                        rs.getLong("user_id"),
                        rs.getString("recipient_name"),
                        rs.getString("phone"),
                        rs.getString("province_code"),
                        rs.getString("province_name"),
                        rs.getString("district_code"),
                        rs.getString("district_name"),
                        rs.getString("ward_code"),
                        rs.getString("ward_name"),
                        rs.getString("street"),
                        rs.getBoolean("is_default")
                ),
                userId
        );

        return addresses.stream().findFirst();
    }

    @Transactional
    public AddressResponse saveDefault(long userId, SaveAddressRequest request) {
        // Khóa dòng user để hai yêu cầu đồng thời không tạo hai địa chỉ mặc định.
        jdbc.queryForObject(
                "SELECT id FROM users WHERE id = ? FOR UPDATE",
                Long.class,
                userId
        );

        Optional<AddressResponse> current = findDefault(userId);

        jdbc.update(
                "UPDATE user_addresses SET is_default = FALSE WHERE user_id = ?",
                userId
        );

        if (current.isPresent()) {
            jdbc.update("""
                    UPDATE user_addresses
                    SET recipient_name = ?, phone = ?,
                        province_code = ?, province_name = ?,
                        district_code = ?, district_name = ?,
                        ward_code = ?, ward_name = ?, street = ?,
                        is_default = TRUE
                    WHERE id = ? AND user_id = ?
                    """,
                    request.recipient().trim(),
                    request.phone().trim(),
                    request.provinceCode(),
                    request.province(),
                    request.districtCode(),
                    request.district(),
                    request.wardCode(),
                    request.ward(),
                    request.street().trim(),
                    current.get().id(),
                    userId
            );
        } else {
            jdbc.update("""
                    INSERT INTO user_addresses
                        (user_id, recipient_name, phone,
                         province_code, province_name,
                         district_code, district_name,
                         ward_code, ward_name, street, is_default)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                    """,
                    userId,
                    request.recipient().trim(),
                    request.phone().trim(),
                    request.provinceCode(),
                    request.province(),
                    request.districtCode(),
                    request.district(),
                    request.wardCode(),
                    request.ward(),
                    request.street().trim()
            );
        }

        return findDefault(userId).orElseThrow();
    }

    @Transactional
    public void deleteDefault(long userId) {
        jdbc.queryForObject(
                "SELECT id FROM users WHERE id = ? FOR UPDATE",
                Long.class,
                userId
        );

        findDefault(userId).ifPresent(address ->
                jdbc.update(
                        "DELETE FROM user_addresses WHERE id = ? AND user_id = ?",
                        address.id(),
                        userId
                )
        );
    }

    public record SaveAddressRequest(
            @NotBlank @Size(max = 150) String recipient,
            @NotBlank
            @Pattern(regexp = "^(?:0[35789][0-9]{8}|\\+84[35789][0-9]{8})$")
            String phone,
            @NotBlank String provinceCode,
            @NotBlank String province,
            @NotBlank String districtCode,
            @NotBlank String district,
            @NotBlank String wardCode,
            @NotBlank String ward,
            @NotBlank @Size(max = 255) String street
    ) {}

    public record AddressResponse(
            Long id,
            Long userId,
            String recipient,
            String phone,
            String provinceCode,
            String province,
            String districtCode,
            String district,
            String wardCode,
            String ward,
            String street,
            boolean isDefault
    ) {}
}