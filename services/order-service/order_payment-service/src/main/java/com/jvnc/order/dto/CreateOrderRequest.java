package com.jvnc.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record CreateOrderRequest(
        @NotBlank(message = "Tên người nhận không được để trống") String customerName,
        @NotBlank(message = "Số điện thoại không được để trống") String customerPhone,
        String customerEmail,
        @NotBlank(message = "Địa chỉ giao hàng không được để trống") String shippingAddress,
        @NotBlank(message = "Phương thức thanh toán không được để trống") String paymentMethod,
        String voucherCode,
        String note,
        @NotEmpty(message = "Đơn hàng phải có ít nhất 1 sản phẩm") @Valid List<OrderItemRequest> items
) {}
