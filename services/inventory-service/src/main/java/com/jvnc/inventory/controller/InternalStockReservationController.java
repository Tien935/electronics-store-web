package com.jvnc.inventory.controller;

import com.jvnc.inventory.dto.request.ReserveStockRequest;
import com.jvnc.inventory.service.StockReservationService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
@RequestMapping("/api/internal/stocks/reservations")
public class InternalStockReservationController {

    private final StockReservationService reservationService;
    private final byte[] expectedApiKey;

    public InternalStockReservationController(
            StockReservationService reservationService,
            @Value("${app.internal.api-key}") String apiKey
    ) {
        if (apiKey == null || apiKey.length() < 32) {
            throw new IllegalStateException(
                    "INTERNAL_API_KEY phải có ít nhất 32 ký tự"
            );
        }

        this.reservationService = reservationService;
        this.expectedApiKey = apiKey.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping
    public ResponseEntity<Void> reserve(
            @RequestHeader(value = "X-Internal-Api-Key", required = false)
            String apiKey,
            @Valid @RequestBody ReserveStockRequest request
    ) {
        verifyApiKey(apiKey);

        reservationService.reserve(request.orderId(), request.items());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{orderId}/release")
    public ResponseEntity<Void> release(
            @RequestHeader(value = "X-Internal-Api-Key", required = false)
            String apiKey,
            @PathVariable Long orderId
    ) {
        verifyApiKey(apiKey);

        reservationService.release(orderId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{orderId}/commit")
    public ResponseEntity<Void> commit(
            @RequestHeader(value = "X-Internal-Api-Key", required = false)
            String apiKey,
            @PathVariable Long orderId
    ) {
        verifyApiKey(apiKey);

        reservationService.commit(orderId);
        return ResponseEntity.noContent().build();
    }

    private void verifyApiKey(String suppliedApiKey) {
        if (suppliedApiKey == null
                || !MessageDigest.isEqual(
                expectedApiKey,
                suppliedApiKey.getBytes(StandardCharsets.UTF_8)
        )) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Không được phép gọi API nội bộ"
            );
        }
    }
}