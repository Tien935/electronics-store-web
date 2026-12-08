package com.jvnc.order.controller;

import com.jvnc.order.dto.CreateVoucherRequest;
import com.jvnc.order.dto.VoucherValidationResponse;
import com.jvnc.order.model.Voucher;
import com.jvnc.order.service.VoucherService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
public class VoucherController {

    private final VoucherService voucherService;

    public VoucherController(VoucherService voucherService) {
        this.voucherService = voucherService;
    }

    @GetMapping("/api/vouchers")
    public List<Voucher> getActiveVouchers() {
        return voucherService.getActiveVouchers();
    }

    @GetMapping("/api/vouchers/validate")
    public VoucherValidationResponse validateVoucher(
            @RequestParam String code,
            @RequestParam BigDecimal orderAmount,
            Authentication authentication
    ) {
        Long userId = null;
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            try {
                Object claim = jwt.getClaim("userId");
                userId = claim instanceof Number n ? n.longValue() : Long.parseLong(jwt.getSubject());
            } catch (Exception ignored) {}
        }
        return voucherService.validateVoucher(code, orderAmount, userId);
    }

    @GetMapping("/api/admin/vouchers")
    public List<Voucher> getAllVouchers() {
        return voucherService.getAllVouchers();
    }

    @PostMapping("/api/admin/vouchers")
    public ResponseEntity<Voucher> createVoucher(@Valid @RequestBody CreateVoucherRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(voucherService.createVoucher(request));
    }

    @PutMapping("/api/admin/vouchers/{id}")
    public Voucher updateVoucher(@PathVariable Long id, @Valid @RequestBody CreateVoucherRequest request) {
        return voucherService.updateVoucher(id, request);
    }

    @DeleteMapping("/api/admin/vouchers/{id}")
    public ResponseEntity<Void> deleteVoucher(@PathVariable Long id) {
        voucherService.deleteVoucher(id);
        return ResponseEntity.noContent().build();
    }
}
