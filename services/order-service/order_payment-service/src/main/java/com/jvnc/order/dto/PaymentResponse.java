package com.jvnc.order.dto;

import com.jvnc.order.model.Payment;

public record PaymentResponse(
        Payment payment,
        String paymentUrl,
        String qrContent,
        String message
) {}
