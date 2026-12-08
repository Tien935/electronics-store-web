package com.jvnc.order.service;

import com.jvnc.order.dao.OrderDao;
import com.jvnc.order.dao.PaymentDao;
import com.jvnc.order.model.Order;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class PaymentServiceTest {

    @Test
    void buildVnpayUrlContainsSignedHashAndAmount() {
        PaymentDao paymentDao = Mockito.mock(PaymentDao.class);
        OrderDao orderDao = Mockito.mock(OrderDao.class);
        PaymentService service = new PaymentService(
                paymentDao,
                orderDao,
                "TECHMART01",
                "TECHMARTVNPAYSANDBOXSECRETKEY2026",
                "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
                "http://localhost:3000/checkout/success"
        );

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
}
