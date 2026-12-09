package com.jvnc.order.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CreateVoucherRequest(
        @NotBlank(message = "Mã voucher không được để trống") String code,
        @NotBlank(message = "Tiêu đề voucher không được để trống") String title,
        @NotBlank(message = "Loại giảm giá không được để trống (FIXED_AMOUNT | PERCENTAGE)") String discountType,
        @NotNull(message = "Giá trị giảm không được để trống") @Positive(message = "Giá trị giảm phải > 0") BigDecimal discountValue,
        BigDecimal minOrderAmount,
        BigDecimal maxDiscountAmount,
        @NotNull(message = "Giới hạn lượt dùng không được để trống") @Min(1) Integer usageLimit,
        @NotNull(message = "Ngày bắt đầu không được để trống") LocalDateTime startDate,
        @NotNull(message = "Ngày kết thúc không được để trống") LocalDateTime endDate,
        String status,
        Boolean firstOrderOnly
) {}
