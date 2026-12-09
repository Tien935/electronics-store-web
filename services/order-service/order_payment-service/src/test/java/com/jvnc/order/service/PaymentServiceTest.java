package com.jvnc.order.service;

import com.jvnc.order.dao.OrderDao;
import com.jvnc.order.dao.PaymentDao;
import com.jvnc.order.dto.CreatePaymentRequest;
import com.jvnc.order.exception.ApiException;
import com.jvnc.order.model.Order;
import com.jvnc.order.model.Payment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentServiceTest {

    private PaymentDao paymentDao;
    private OrderDao orderDao;
    private PaymentService service;

    @BeforeEach
    void setUp() {
        paymentDao = Mockito.mock(PaymentDao.class);
        orderDao = Mockito.mock(OrderDao.class);
        service = new PaymentService(
                paymentDao,
                orderDao,
                "TECHMART01",
                "TECHMARTVNPAYSANDBOXSECRETKEY2026",
                "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
                "http://localhost:3000/checkout/success",
                true
        );
    }

    @Test
    void buildVnpayUrlContainsSignedHashAndAmount() {
        Order order = new Order();
        order.setId(1L);
        order.setOrderCode("ORD-20261206-TEST01");
        order.setFinalAmount(BigDecimal.valueOf(15_000_000));

        String url = service.buildVnpayUrl(order, "TXN-TEST-01", "http://localhost:3000/checkout/success", "NCB", "127.0.0.1");
        assertTrue(url.startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?"));
        assertTrue(url.contains("vnp_Amount=1500000000"));
        assertTrue(url.contains("vnp_TxnRef=TXN-TEST-01"));
        assertTrue(url.contains("vnp_SecureHash="));
    }

    @Test
    void handleVnpayCallbackRejectsMissingSignature() {
        Map<String, String> params = new HashMap<>();
        params.put("vnp_TxnRef", "TXN-TEST-01");
        params.put("vnp_ResponseCode", "00");
        params.put("vnp_Amount", "1500000000");

        Map<String, Object> result = service.handleVnpayCallback(params);
        assertEquals("97", result.get("RspCode"));
        verify(paymentDao, never()).markPaid(any(), any(), any(), any());
    }

    @Test
    void handleVnpayCallbackRejectsInvalidSignature() {
        Map<String, String> params = new HashMap<>();
        params.put("vnp_TxnRef", "TXN-TEST-01");
        params.put("vnp_ResponseCode", "00");
        params.put("vnp_Amount", "1500000000");
        params.put("vnp_SecureHash", "invalid-signature");

        Map<String, Object> result = service.handleVnpayCallback(params);
        assertEquals("97", result.get("RspCode"));
        verify(paymentDao, never()).markPaid(any(), any(), any(), any());
    }

    @Test
    void handleVnpayCallbackRejectsMismatchedAmount() {
        Payment payment = new Payment();
        payment.setId(10L);
        payment.setOrderId(1L);
        payment.setOrderCode("ORD-20261206-TEST01");
        payment.setTransactionRef("TXN-TEST-01");
        payment.setAmount(BigDecimal.valueOf(15_000_000));
        payment.setStatus("UNPAID");
        when(paymentDao.findByTransactionRef("TXN-TEST-01")).thenReturn(Optional.of(payment));

        Map<String, String> params = new HashMap<>();
        params.put("vnp_TxnRef", "TXN-TEST-01");
        params.put("vnp_ResponseCode", "00");
        params.put("vnp_Amount", "100000");
        params.put("vnp_SecureHash", service.signVnpayParams(params));

        Map<String, Object> result = service.handleVnpayCallback(params);
        assertEquals("04", result.get("RspCode"));
        verify(paymentDao, never()).markPaid(any(), any(), any(), any());
    }

    @Test
    void handleVnpayCallbackCompletesPaymentOnValidSignatureAndSuccessCode() {
        Payment payment = new Payment();
        payment.setId(10L);
        payment.setOrderId(1L);
        payment.setOrderCode("ORD-20261206-TEST01");
        payment.setTransactionRef("TXN-TEST-01");
        payment.setAmount(BigDecimal.valueOf(15_000_000));
        payment.setStatus("UNPAID");

        Order order = new Order();
        order.setId(1L);
        order.setStatus("PENDING");

        when(paymentDao.findByTransactionRef("TXN-TEST-01")).thenReturn(Optional.of(payment));
        when(orderDao.findById(1L)).thenReturn(Optional.of(order));

        Map<String, String> params = new HashMap<>();
        params.put("vnp_TxnRef", "TXN-TEST-01");
        params.put("vnp_ResponseCode", "00");
        params.put("vnp_BankCode", "NCB");
        params.put("vnp_Amount", "1500000000");
        params.put("vnp_SecureHash", service.signVnpayParams(params));

        Map<String, Object> result = service.handleVnpayCallback(params);
        assertEquals("00", result.get("RspCode"));
        verify(paymentDao).markPaid(eq(10L), eq("00"), eq("NCB"), anyString());
        verify(orderDao).updateOrderPaymentStatus(1L, "PAID");
        verify(orderDao).updateOrderStatus(1L, "CONFIRMED");
    }

    @Test
    void handleVnpayCallbackMarksFailedOnNonZeroResponseCode() {
        Payment payment = new Payment();
        payment.setId(10L);
        payment.setOrderId(1L);
        payment.setOrderCode("ORD-20261206-TEST01");
        payment.setTransactionRef("TXN-TEST-01");
        payment.setAmount(BigDecimal.valueOf(15_000_000));
        payment.setStatus("UNPAID");

        Order order = new Order();
        order.setId(1L);
        order.setStatus("PENDING");

        when(paymentDao.findByTransactionRef("TXN-TEST-01")).thenReturn(Optional.of(payment));
        when(orderDao.findById(1L)).thenReturn(Optional.of(order));

        Map<String, String> params = new HashMap<>();
        params.put("vnp_TxnRef", "TXN-TEST-01");
        params.put("vnp_ResponseCode", "24");
        params.put("vnp_Amount", "1500000000");
        params.put("vnp_SecureHash", service.signVnpayParams(params));

        Map<String, Object> result = service.handleVnpayCallback(params);
        assertEquals("00", result.get("RspCode"));
        assertEquals("24", result.get("responseCode"));
        verify(paymentDao).markFailed(eq(10L), eq("FAILED"), eq("24"), anyString());
        verify(paymentDao, never()).markPaid(any(), any(), any(), any());
    }

    @Test
    void createPaymentRejectsCancelledOrder() {
        Order order = new Order();
        order.setId(1L);
        order.setUserId(5L);
        order.setStatus("CANCELLED");
        order.setPaymentStatus("UNPAID");
        when(orderDao.findById(1L)).thenReturn(Optional.of(order));

        CreatePaymentRequest req = new CreatePaymentRequest(1L, "VNPAY", "NCB", null);
        ApiException ex = assertThrows(ApiException.class, () -> service.createPayment(5L, false, req, "127.0.0.1"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void confirmMockPaymentRejectsWhenDisabled() {
        PaymentService prodService = new PaymentService(
                paymentDao,
                orderDao,
                "TECHMART01",
                "TECHMARTVNPAYSANDBOXSECRETKEY2026",
                "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
                "http://localhost:3000/checkout/success",
                false
        );

        ApiException ex = assertThrows(ApiException.class, () -> prodService.confirmMockPayment(1L, 5L, false));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }
}
