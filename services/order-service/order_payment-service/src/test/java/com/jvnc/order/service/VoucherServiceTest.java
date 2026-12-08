package com.jvnc.order.service;

import com.jvnc.order.dao.OrderDao;
import com.jvnc.order.dao.VoucherDao;
import com.jvnc.order.dto.VoucherValidationResponse;
import com.jvnc.order.model.Voucher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

class VoucherServiceTest {

    private VoucherDao voucherDao;
    private OrderDao orderDao;
    private VoucherService voucherService;

    @BeforeEach
    void setUp() {
        voucherDao = Mockito.mock(VoucherDao.class);
        orderDao = Mockito.mock(OrderDao.class);
        voucherService = new VoucherService(voucherDao, orderDao);
    }

    @Test
    void validatePercentageVoucherAppliesMaxCap() {
        Voucher v = new Voucher();
        v.setCode("GIAM10");
        v.setDiscountType("PERCENTAGE");
        v.setDiscountValue(BigDecimal.valueOf(10));
        v.setMinOrderAmount(BigDecimal.valueOf(5_000_000));
        v.setMaxDiscountAmount(BigDecimal.valueOf(1_000_000));
        v.setUsageLimit(200);
        v.setUsedCount(5);
        v.setStartDate(LocalDateTime.now().minusDays(1));
        v.setEndDate(LocalDateTime.now().plusDays(10));
        v.setStatus("ACTIVE");
        v.setFirstOrderOnly(false);

        when(voucherDao.findByCode("GIAM10")).thenReturn(Optional.of(v));

        VoucherValidationResponse resp = voucherService.validateVoucher("GIAM10", BigDecimal.valueOf(30_000_000), 1L);
        assertTrue(resp.valid());
        assertEquals(0, BigDecimal.valueOf(1_000_000).compareTo(resp.discountAmount()));
        assertEquals(0, BigDecimal.valueOf(29_000_000).compareTo(resp.finalAmount()));
    }

    @Test
    void validateFirstOrderOnlyRejectsReturningCustomer() {
        Voucher v = new Voucher();
        v.setCode("LANDAU10");
        v.setDiscountType("PERCENTAGE");
        v.setDiscountValue(BigDecimal.valueOf(10));
        v.setMinOrderAmount(BigDecimal.ZERO);
        v.setMaxDiscountAmount(BigDecimal.valueOf(1_000_000));
        v.setUsageLimit(999);
        v.setUsedCount(0);
        v.setStartDate(LocalDateTime.now().minusDays(1));
        v.setEndDate(LocalDateTime.now().plusDays(10));
        v.setStatus("ACTIVE");
        v.setFirstOrderOnly(true);

        when(voucherDao.findByCode("LANDAU10")).thenReturn(Optional.of(v));
        when(orderDao.countActiveOrdersByUserId(2L)).thenReturn(1);

        VoucherValidationResponse resp = voucherService.validateVoucher("LANDAU10", BigDecimal.valueOf(10_000_000), 2L);
        assertFalse(resp.valid());
    }
}
