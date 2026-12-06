package com.jvnc.order.dto;

import com.jvnc.order.model.Voucher;

import java.math.BigDecimal;

public record VoucherValidationResponse(
        boolean valid,
        String message,
        Voucher voucher,
        BigDecimal discountAmount,
        BigDecimal finalAmount
) {}
