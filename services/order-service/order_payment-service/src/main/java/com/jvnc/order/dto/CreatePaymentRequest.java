package com.jvnc.order.dto;

import jakarta.validation.constraints.NotNull;

public record CreatePaymentRequest(
        @NotNull(message = "orderId không được để trống") Long orderId,
        String paymentMethod,
        String bankCode,
        String returnUrl
) {}
