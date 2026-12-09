package com.jvnc.inventory.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ReserveItemRequest(
        @NotNull @Positive Long productId,
        @Positive int quantity
) {
}