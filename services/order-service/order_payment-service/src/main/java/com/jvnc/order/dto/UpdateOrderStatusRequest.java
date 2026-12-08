package com.jvnc.order.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.Map;

public record UpdateOrderStatusRequest(
        @NotBlank(message = "Trạng thái mới không được để trống") String status,
        String reason,
        Map<Long, String> itemImeis
) {}
