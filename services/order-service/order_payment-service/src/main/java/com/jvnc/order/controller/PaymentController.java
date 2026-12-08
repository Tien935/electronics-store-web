package com.jvnc.order.controller;

import com.jvnc.order.config.AuthUtil;
import com.jvnc.order.dto.CreatePaymentRequest;
import com.jvnc.order.dto.PaymentResponse;
import com.jvnc.order.model.Payment;
import com.jvnc.order.service.PaymentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/create")
    public PaymentResponse createPayment(
            @Valid @RequestBody CreatePaymentRequest request,
            Authentication authentication,
            HttpServletRequest servletRequest
    ) {
        Long userId = AuthUtil.extractUserId(authentication);
        boolean isStaff = AuthUtil.isStaffOrAdmin(authentication);
        return paymentService.createPayment(userId, isStaff, request, servletRequest.getRemoteAddr());
    }

    @GetMapping("/order/{orderId}")
    public Payment getPaymentByOrder(@PathVariable Long orderId, Authentication authentication) {
        Long userId = AuthUtil.extractUserId(authentication);
        boolean isStaff = AuthUtil.isStaffOrAdmin(authentication);
        return paymentService.getPaymentByOrderId(orderId, userId, isStaff);
    }

    @PostMapping("/{orderId}/confirm-mock")
    public PaymentResponse confirmMock(@PathVariable Long orderId, Authentication authentication) {
        Long userId = AuthUtil.extractUserId(authentication);
        boolean isStaff = AuthUtil.isStaffOrAdmin(authentication);
        return paymentService.confirmMockPayment(orderId, userId, isStaff);
    }

    @GetMapping("/vnpay/return")
    public Map<String, Object> vnpayReturn(@RequestParam Map<String, String> params) {
        return paymentService.handleVnpayCallback(params);
    }

    @RequestMapping(value = "/vnpay/ipn", method = {RequestMethod.GET, RequestMethod.POST})
    public Map<String, Object> vnpayIpn(@RequestParam Map<String, String> params) {
        return paymentService.handleVnpayCallback(params);
    }
}
