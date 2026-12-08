package com.jvnc.order.service;

import com.jvnc.order.dao.OrderDao;
import com.jvnc.order.dao.VoucherDao;
import com.jvnc.order.dto.CreateVoucherRequest;
import com.jvnc.order.dto.VoucherValidationResponse;
import com.jvnc.order.exception.ApiException;
import com.jvnc.order.model.Voucher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class VoucherService {

    private final VoucherDao voucherDao;
    private final OrderDao orderDao;

    public VoucherService(VoucherDao voucherDao, OrderDao orderDao) {
        this.voucherDao = voucherDao;
        this.orderDao = orderDao;
    }

    public List<Voucher> getActiveVouchers() {
        return voucherDao.findAllActive();
    }

    public List<Voucher> getAllVouchers() {
        return voucherDao.findAll();
    }

    public VoucherValidationResponse validateVoucher(String code, BigDecimal orderAmount, Long userId) {
        if (code == null || code.isBlank()) {
            return new VoucherValidationResponse(false, "Vui lòng nhập mã khuyến mãi.", null, BigDecimal.ZERO, orderAmount);
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        Voucher voucher = voucherDao.findByCode(normalized).orElse(null);
        if (voucher == null) {
            return new VoucherValidationResponse(false, "Mã khuyến mãi không tồn tại.", null, BigDecimal.ZERO, orderAmount);
        }
        LocalDateTime now = LocalDateTime.now();
        if (!"ACTIVE".equalsIgnoreCase(voucher.getStatus())) {
            return new VoucherValidationResponse(false, "Mã khuyến mãi hiện không khả dụng.", voucher, BigDecimal.ZERO, orderAmount);
        }
        if ((voucher.getStartDate() != null && now.isBefore(voucher.getStartDate()))
                || (voucher.getEndDate() != null && now.isAfter(voucher.getEndDate()))) {
            return new VoucherValidationResponse(false, "Mã khuyến mãi đã hết hạn hoặc chưa bắt đầu.", voucher, BigDecimal.ZERO, orderAmount);
        }
        if (voucher.getUsedCount() >= voucher.getUsageLimit()) {
            return new VoucherValidationResponse(false, "Mã khuyến mãi đã hết lượt sử dụng.", voucher, BigDecimal.ZERO, orderAmount);
        }
        if (voucher.isFirstOrderOnly() && userId != null && orderDao.countActiveOrdersByUserId(userId) > 0) {
            return new VoucherValidationResponse(false, "Mã chỉ áp dụng cho đơn hàng đầu tiên.", voucher, BigDecimal.ZERO, orderAmount);
        }
        if (voucher.getMinOrderAmount() != null && orderAmount.compareTo(voucher.getMinOrderAmount()) < 0) {
            return new VoucherValidationResponse(
                    false,
                    "Đơn hàng chưa đạt giá trị tối thiểu " + voucher.getMinOrderAmount().toPlainString() + "đ.",
                    voucher,
                    BigDecimal.ZERO,
                    orderAmount
            );
        }

        BigDecimal discount = calculateDiscount(voucher, orderAmount);
        BigDecimal finalAmount = orderAmount.subtract(discount).max(BigDecimal.ZERO);
        return new VoucherValidationResponse(true, "Áp dụng mã khuyến mãi thành công.", voucher, discount, finalAmount);
    }

    public BigDecimal calculateDiscount(Voucher voucher, BigDecimal orderAmount) {
        if (voucher == null || orderAmount == null || orderAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal discount;
        if ("PERCENTAGE".equalsIgnoreCase(voucher.getDiscountType())) {
            discount = orderAmount
                    .multiply(voucher.getDiscountValue())
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
            if (voucher.getMaxDiscountAmount() != null && discount.compareTo(voucher.getMaxDiscountAmount()) > 0) {
                discount = voucher.getMaxDiscountAmount();
            }
        } else {
            discount = voucher.getDiscountValue();
        }
        return discount.min(orderAmount).max(BigDecimal.ZERO);
    }

    public Voucher createVoucher(CreateVoucherRequest request) {
        String code = request.code().trim().toUpperCase(Locale.ROOT);
        if (voucherDao.findByCode(code).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "Mã voucher đã tồn tại: " + code);
        }
        Voucher voucher = mapToVoucher(request, code);
        Long id = voucherDao.insert(voucher);
        return voucherDao.findById(id).orElse(voucher);
    }

    public Voucher updateVoucher(Long id, CreateVoucherRequest request) {
        voucherDao.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy voucher id=" + id));
        String code = request.code().trim().toUpperCase(Locale.ROOT);
        Voucher voucher = mapToVoucher(request, code);
        voucherDao.update(id, voucher);
        return voucherDao.findById(id).orElse(voucher);
    }

    public void deleteVoucher(Long id) {
        int deleted = voucherDao.deleteById(id);
        if (deleted == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy voucher id=" + id);
        }
    }

    private Voucher mapToVoucher(CreateVoucherRequest request, String normalizedCode) {
        String type = request.discountType().trim().toUpperCase(Locale.ROOT);
        if (!"FIXED_AMOUNT".equals(type) && !"PERCENTAGE".equals(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "discountType phải là FIXED_AMOUNT hoặc PERCENTAGE");
        }
        Voucher v = new Voucher();
        v.setCode(normalizedCode);
        v.setTitle(request.title().trim());
        v.setDiscountType(type);
        v.setDiscountValue(request.discountValue());
        v.setMinOrderAmount(request.minOrderAmount() != null ? request.minOrderAmount() : BigDecimal.ZERO);
        v.setMaxDiscountAmount(request.maxDiscountAmount());
        v.setUsageLimit(request.usageLimit());
        v.setStartDate(request.startDate());
        v.setEndDate(request.endDate());
        v.setStatus(request.status() != null && !request.status().isBlank() ? request.status().trim().toUpperCase(Locale.ROOT) : "ACTIVE");
        v.setFirstOrderOnly(Boolean.TRUE.equals(request.firstOrderOnly()));
        return v;
    }
}
