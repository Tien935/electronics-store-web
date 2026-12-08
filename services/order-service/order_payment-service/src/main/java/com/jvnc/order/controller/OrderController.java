package com.jvnc.order.controller;

import com.jvnc.order.config.AuthUtil;
import com.jvnc.order.dto.CreateOrderRequest;
import com.jvnc.order.dto.OrderDetailResponse;
import com.jvnc.order.dto.UpdateOrderStatusRequest;
import com.jvnc.order.model.Order;
import com.jvnc.order.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping("/api/orders")
    public ResponseEntity<OrderDetailResponse> createOrder(
            @Valid @RequestBody CreateOrderRequest request,
            Authentication authentication
    ) {
        Long userId = AuthUtil.extractUserId(authentication);
        return ResponseEntity.status(HttpStatus.CREATED).body(orderService.createOrder(userId, request));
    }

    @GetMapping("/api/orders/my")
    public List<Order> getMyOrders(Authentication authentication) {
        Long userId = AuthUtil.extractUserId(authentication);
        return orderService.getMyOrders(userId);
    }

    @GetMapping("/api/orders/{id}")
    public OrderDetailResponse getOrderDetail(@PathVariable Long id, Authentication authentication) {
        Long userId = AuthUtil.extractUserId(authentication);
        boolean isStaff = AuthUtil.isStaffOrAdmin(authentication);
        return orderService.getOrderDetail(id, userId, isStaff);
    }

    @GetMapping("/api/orders/code/{orderCode}")
    public OrderDetailResponse getOrderByCode(@PathVariable String orderCode, Authentication authentication) {
        Long userId = AuthUtil.extractUserId(authentication);
        boolean isStaff = AuthUtil.isStaffOrAdmin(authentication);
        return orderService.getOrderByCode(orderCode, userId, isStaff);
    }

    @PostMapping("/api/orders/{id}/cancel")
    public OrderDetailResponse cancelOrder(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication
    ) {
        Long userId = AuthUtil.extractUserId(authentication);
        boolean isStaff = AuthUtil.isStaffOrAdmin(authentication);
        String reason = body != null ? body.get("reason") : null;
        return orderService.cancelOrder(id, userId, isStaff, reason);
    }

    @GetMapping({"/api/staff/orders", "/api/admin/orders"})
    public List<Order> listAllOrders(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword
    ) {
        return orderService.getAllOrders(status, keyword);
    }

    @PatchMapping({"/api/staff/orders/{id}/status", "/api/admin/orders/{id}/status"})
    public OrderDetailResponse updateOrderStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateOrderStatusRequest request,
            Authentication authentication
    ) {
        return orderService.updateOrderStatus(id, request, AuthUtil.extractActor(authentication));
    }
}
