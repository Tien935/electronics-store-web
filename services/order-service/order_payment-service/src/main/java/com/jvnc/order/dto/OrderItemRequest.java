package com.jvnc.order.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record OrderItemRequest(
        @NotNull(message = "productId không được để trống") Long productId,
        String productCode,
        String sku,
        @NotBlank(message = "productName không được để trống") String productName,
        String productImage,
        String variantName,
        @NotNull(message = "unitPrice không được để trống") @Positive(message = "unitPrice phải > 0") BigDecimal unitPrice,
        @NotNull(message = "quantity không được để trống") @Min(value = 1, message = "quantity phải >= 1") Integer quantity
) {}
