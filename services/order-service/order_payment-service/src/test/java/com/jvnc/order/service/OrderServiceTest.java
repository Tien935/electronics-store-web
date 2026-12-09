package com.jvnc.order.service;

import com.jvnc.order.dao.OrderDao;
import com.jvnc.order.dao.PaymentDao;
import com.jvnc.order.dao.VoucherDao;
import com.jvnc.order.dto.*;
import com.jvnc.order.exception.ApiException;
import com.jvnc.order.model.Order;
import com.jvnc.order.model.Payment;
import com.jvnc.order.model.Voucher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderServiceTest {

    private OrderDao orderDao;
    private VoucherDao voucherDao;
    private PaymentDao paymentDao;
    private VoucherService voucherService;
    private OrderService orderService;

    @BeforeEach
    void setUp() {
        orderDao = Mockito.mock(OrderDao.class);
        voucherDao = Mockito.mock(VoucherDao.class);
        paymentDao = Mockito.mock(PaymentDao.class);
        voucherService = Mockito.mock(VoucherService.class);
        orderService = new OrderService(orderDao, voucherDao, paymentDao, voucherService);
    }

    @Test
    void createOrderAppliesVoucherAndCreatesPayment() {
        Voucher voucher = new Voucher();
        voucher.setCode("GIAM500K");
        when(voucherService.validateVoucher("GIAM500K", BigDecimal.valueOf(20_000_000), 7L))
                .thenReturn(new VoucherValidationResponse(
                        true, "OK", voucher, BigDecimal.valueOf(500_000), BigDecimal.valueOf(19_500_000)
                ));
        when(voucherDao.incrementUsedCountIfAvailable("GIAM500K")).thenReturn(1);
        when(orderDao.insertOrder(any(Order.class))).thenReturn(100L);

        Order savedOrder = new Order();
        savedOrder.setId(100L);
        savedOrder.setUserId(7L);
        savedOrder.setStatus("PENDING");
        savedOrder.setFinalAmount(BigDecimal.valueOf(19_500_000));
        when(orderDao.findById(100L)).thenReturn(Optional.of(savedOrder));
        when(orderDao.findItemsByOrderId(100L)).thenReturn(List.of());
        when(orderDao.findHistoryByOrderId(100L)).thenReturn(List.of());
        when(paymentDao.findByOrderId(100L)).thenReturn(Optional.empty());

        CreateOrderRequest req = new CreateOrderRequest(
                "Nguyen Van A",
                "0901234567",
                "a@example.com",
                "Ha Noi",
                "vnpay",
                "GIAM500K",
                "Giao gio hanh chinh",
                List.of(new OrderItemRequest(1L, "IP16", "SKU-IP16", "iPhone 16", null, "256GB", BigDecimal.valueOf(20_000_000), 1))
        );

        OrderDetailResponse response = orderService.createOrder(7L, req);
        assertEquals(100L, response.order().getId());

        ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
        verify(orderDao).insertOrder(orderCaptor.capture());
        assertEquals(0, BigDecimal.valueOf(19_500_000).compareTo(orderCaptor.getValue().getFinalAmount()));
        assertEquals("VNPAY", orderCaptor.getValue().getPaymentMethod());
        verify(paymentDao).insert(any(Payment.class));
        verify(orderDao).insertOrderItem(any());
    }

    @Test
    void createOrderRejectsInvalidPaymentMethod() {
        CreateOrderRequest req = new CreateOrderRequest(
                "Nguyen Van A",
                "0901234567",
                null,
                "Ha Noi",
                "CRYPTO",
                null,
                null,
                List.of(new OrderItemRequest(1L, null, null, "iPhone 16", null, null, BigDecimal.valueOf(10_000_000), 1))
        );

        ApiException ex = assertThrows(ApiException.class, () -> orderService.createOrder(7L, req));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void cancelOrderRestoresVoucherUsageAndLogsHistory() {
        Order order = new Order();
        order.setId(50L);
        order.setUserId(7L);
        order.setStatus("PENDING");
        order.setVoucherCode("GIAM10");
        when(orderDao.findById(50L)).thenReturn(Optional.of(order));
        when(orderDao.findItemsByOrderId(50L)).thenReturn(List.of());
        when(orderDao.findHistoryByOrderId(50L)).thenReturn(List.of());
        when(paymentDao.findByOrderId(50L)).thenReturn(Optional.empty());

        orderService.cancelOrder(50L, 7L, false, "Đổi ý");

        verify(orderDao).updateOrderStatus(50L, "CANCELLED");
        verify(voucherDao).decrementUsedCount("GIAM10");
        verify(orderDao).insertStatusHistory(50L, "PENDING", "CANCELLED", "CANCEL_ORDER", "Đổi ý", "CUSTOMER_7");
    }

    @Test
    void cancelOrderRejectsNonPendingOrder() {
        Order order = new Order();
        order.setId(50L);
        order.setUserId(7L);
        order.setStatus("SHIPPING");
        when(orderDao.findById(50L)).thenReturn(Optional.of(order));

        ApiException ex = assertThrows(ApiException.class, () -> orderService.cancelOrder(50L, 7L, false, "Hủy"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void updateOrderStatusRejectsInvalidTransition() {
        Order order = new Order();
        order.setId(60L);
        order.setStatus("DELIVERED");
        when(orderDao.findById(60L)).thenReturn(Optional.of(order));

        UpdateOrderStatusRequest req = new UpdateOrderStatusRequest("PENDING", "Quay ngược", null);
        ApiException ex = assertThrows(ApiException.class, () -> orderService.updateOrderStatus(60L, req, "staff@techmart.vn"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        verify(orderDao, never()).updateOrderStatus(anyLong(), anyString());
    }

    @Test
    void updateOrderStatusMarksCodOrderPaidOnDelivered() {
        Order order = new Order();
        order.setId(61L);
        order.setStatus("SHIPPING");
        order.setPaymentMethod("COD");
        order.setPaymentStatus("UNPAID");

        Payment payment = new Payment();
        payment.setId(90L);
        payment.setOrderId(61L);

        when(orderDao.findById(61L)).thenReturn(Optional.of(order));
        when(paymentDao.findByOrderId(61L)).thenReturn(Optional.of(payment));
        when(orderDao.findItemsByOrderId(61L)).thenReturn(List.of());
        when(orderDao.findHistoryByOrderId(61L)).thenReturn(List.of());

        UpdateOrderStatusRequest req = new UpdateOrderStatusRequest("DELIVERED", "Đã giao thành công", null);
        orderService.updateOrderStatus(61L, req, "staff@techmart.vn");

        verify(orderDao).updateOrderStatus(61L, "DELIVERED");
        verify(orderDao).updateOrderPaymentStatus(61L, "PAID");
        verify(paymentDao).markPaid(90L, "COD_DELIVERED", "COD", "Collected on delivery");
    }
}
