package com.jvnc.order.service;

import com.jvnc.order.dao.OrderDao;
import com.jvnc.order.dao.VoucherDao;
import com.jvnc.order.dto.CreateVoucherRequest;
import com.jvnc.order.dto.VoucherValidationResponse;
import com.jvnc.order.exception.ApiException;
import com.jvnc.order.model.Voucher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;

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

    @Test
    void validateVoucherRejectsWhenAlreadyUsedBySameUser() {
        Voucher v = new Voucher();
        v.setCode("GIAM10");
        v.setDiscountType("PERCENTAGE");
        v.setDiscountValue(BigDecimal.valueOf(10));
        v.setMinOrderAmount(BigDecimal.valueOf(5_000_000));
        v.setMaxDiscountAmount(BigDecimal.valueOf(1_000_000));
        v.setUsageLimit(200);
        v.setUsedCount(1);
        v.setStartDate(LocalDateTime.now().minusDays(1));
        v.setEndDate(LocalDateTime.now().plusDays(10));
        v.setStatus("ACTIVE");
        v.setFirstOrderOnly(false);

        when(voucherDao.findByCode("GIAM10")).thenReturn(Optional.of(v));
        when(orderDao.countActiveOrdersByUserIdAndVoucherCode(5L, "GIAM10")).thenReturn(1);

        VoucherValidationResponse resp = voucherService.validateVoucher("GIAM10", BigDecimal.valueOf(10_000_000), 5L);
        assertFalse(resp.valid());
        assertTrue(resp.message().contains("1 lần"));
    }

    @Test
    void validateVoucherRejectsNegativeOrderAmount() {
        VoucherValidationResponse resp = voucherService.validateVoucher("GIAM10", BigDecimal.valueOf(-100), 1L);
        assertFalse(resp.valid());
    }

    @Test
    void createVoucherRejectsPercentageOver100() {
        CreateVoucherRequest req = new CreateVoucherRequest(
                "BADPCT",
                "Giảm quá 100%",
                "PERCENTAGE",
                BigDecimal.valueOf(150),
                BigDecimal.ZERO,
                null,
                10,
                LocalDateTime.now(),
                LocalDateTime.now().plusDays(5),
                "ACTIVE",
                false
        );
        when(voucherDao.findByCode("BADPCT")).thenReturn(Optional.empty());

        ApiException ex = assertThrows(ApiException.class, () -> voucherService.createVoucher(req));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void createVoucherRejectsEndDateBeforeStartDate() {
        LocalDateTime now = LocalDateTime.now();
        CreateVoucherRequest req = new CreateVoucherRequest(
                "BADDATE",
                "Ngày không hợp lệ",
                "FIXED_AMOUNT",
                BigDecimal.valueOf(100_000),
                BigDecimal.ZERO,
                null,
                10,
                now.plusDays(5),
                now.plusDays(1),
                "ACTIVE",
                false
        );
        when(voucherDao.findByCode("BADDATE")).thenReturn(Optional.empty());

        ApiException ex = assertThrows(ApiException.class, () -> voucherService.createVoucher(req));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void updateVoucherRejectsDuplicateCodeOfAnotherVoucher() {
        Voucher current = new Voucher();
        current.setId(1L);
        current.setCode("OLD");

        Voucher other = new Voucher();
        other.setId(2L);
        other.setCode("GIAM10");

        when(voucherDao.findById(1L)).thenReturn(Optional.of(current));
        when(voucherDao.findByCode("GIAM10")).thenReturn(Optional.of(other));

        CreateVoucherRequest req = new CreateVoucherRequest(
                "GIAM10",
                "Trùng mã",
                "FIXED_AMOUNT",
                BigDecimal.valueOf(100_000),
                BigDecimal.ZERO,
                null,
                10,
                LocalDateTime.now(),
                LocalDateTime.now().plusDays(5),
                "ACTIVE",
                false
        );

        ApiException ex = assertThrows(ApiException.class, () -> voucherService.updateVoucher(1L, req));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }
}
