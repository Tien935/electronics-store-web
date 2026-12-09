package com.jvnc.order.service;

import com.jvnc.order.dao.OrderDao;
import com.jvnc.order.dao.PaymentDao;
import com.jvnc.order.dto.CreatePaymentRequest;
import com.jvnc.order.dto.PaymentResponse;
import com.jvnc.order.exception.ApiException;
import com.jvnc.order.model.Order;
import com.jvnc.order.model.Payment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class PaymentService {

    private static final Set<String> VALID_PAYMENT_METHODS = Set.of("COD", "QR", "VNPAY", "MOMO");

    private final PaymentDao paymentDao;
    private final OrderDao orderDao;
    private final String tmnCode;
    private final String hashSecret;
    private final String vnpayPayUrl;
    private final String defaultReturnUrl;
    private final boolean mockConfirmEnabled;

    public PaymentService(
            PaymentDao paymentDao,
            OrderDao orderDao,
            @Value("${app.vnpay.tmn-code}") String tmnCode,
            @Value("${app.vnpay.hash-secret}") String hashSecret,
            @Value("${app.vnpay.pay-url}") String vnpayPayUrl,
            @Value("${app.vnpay.return-url}") String defaultReturnUrl,
            @Value("${app.payment.mock-confirm-enabled:true}") boolean mockConfirmEnabled
    ) {
        this.paymentDao = paymentDao;
        this.orderDao = orderDao;
        this.tmnCode = tmnCode;
        this.hashSecret = hashSecret;
        this.vnpayPayUrl = vnpayPayUrl;
        this.defaultReturnUrl = defaultReturnUrl;
        this.mockConfirmEnabled = mockConfirmEnabled;
    }

    @Transactional
    public PaymentResponse createPayment(Long requesterId, boolean isStaffOrAdmin, CreatePaymentRequest request, String clientIp) {
        Order order = orderDao.findById(request.orderId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng id=" + request.orderId()));
        if (!isStaffOrAdmin && !order.getUserId().equals(requesterId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Bạn không có quyền thanh toán đơn hàng này.");
        }
        if ("CANCELLED".equalsIgnoreCase(order.getStatus()) || "REFUNDED".equalsIgnoreCase(order.getStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Không thể thanh toán đơn hàng đã hủy hoặc đã hoàn tiền.");
        }
        if ("PAID".equalsIgnoreCase(order.getPaymentStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Đơn hàng này đã được thanh toán.");
        }

        String method = request.paymentMethod() != null && !request.paymentMethod().isBlank()
                ? request.paymentMethod().trim().toUpperCase(Locale.ROOT)
                : order.getPaymentMethod();
        if (!VALID_PAYMENT_METHODS.contains(method)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Phương thức thanh toán không hợp lệ: " + method);
        }

        Payment payment = paymentDao.findByOrderId(order.getId()).orElseGet(() -> {
            Payment p = new Payment();
            p.setOrderId(order.getId());
            p.setOrderCode(order.getOrderCode());
            p.setPaymentMethod(method);
            p.setTransactionRef("TXN-" + order.getOrderCode() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT));
            p.setAmount(order.getFinalAmount());
            p.setStatus("UNPAID");
            Long id = paymentDao.insert(p);
            p.setId(id);
            return p;
        });

        String txnRef = payment.getTransactionRef();
        String paymentUrl = null;
        String qrContent = null;
        String message;

        if ("VNPAY".equals(method)) {
            String returnUrl = request.returnUrl() != null && !request.returnUrl().isBlank()
                    ? request.returnUrl()
                    : defaultReturnUrl;
            paymentUrl = buildVnpayUrl(order, txnRef, returnUrl, request.bankCode(), clientIp);
            paymentDao.updatePaymentUrl(payment.getId(), method, txnRef, paymentUrl, request.bankCode());
            message = "Tạo URL thanh toán VNPAY Sandbox thành công.";
        } else if ("QR".equals(method)) {
            qrContent = "TECHMART|ORDER=" + order.getOrderCode() + "|AMOUNT=" + order.getFinalAmount().toBigInteger() + "|REF=" + txnRef;
            paymentUrl = "https://img.vietqr.io/image/VCB-1029384756-compact2.png?amount="
                    + order.getFinalAmount().toBigInteger()
                    + "&addInfo=" + URLEncoder.encode(order.getOrderCode(), StandardCharsets.UTF_8);
            paymentDao.updatePaymentUrl(payment.getId(), method, txnRef, paymentUrl, "VIETQR");
            message = "Tạo mã QR thanh toán thành công.";
        } else if ("MOMO".equals(method)) {
            paymentUrl = "https://test-payment.momo.vn/v2/gateway/pay?orderId=" + order.getOrderCode() + "&amount=" + order.getFinalAmount().toBigInteger();
            paymentDao.updatePaymentUrl(payment.getId(), method, txnRef, paymentUrl, "MOMO");
            message = "Tạo liên kết thanh toán MoMo Sandbox thành công.";
        } else {
            message = "Đơn hàng sử dụng phương thức COD (thanh toán khi nhận hàng).";
        }

        Payment updated = paymentDao.findByOrderId(order.getId()).orElse(payment);
        return new PaymentResponse(updated, paymentUrl, qrContent, message);
    }

    @Transactional
    public Map<String, Object> handleVnpayCallback(Map<String, String> params) {
        String receivedHash = params.get("vnp_SecureHash");
        String txnRef = params.get("vnp_TxnRef");
        String responseCode = params.get("vnp_ResponseCode");
        String bankCode = params.get("vnp_BankCode");
        String amountParam = params.get("vnp_Amount");

        if (txnRef == null || txnRef.isBlank()) {
            return Map.of("RspCode", "99", "Message", "Missing vnp_TxnRef");
        }

        if (receivedHash == null || receivedHash.isBlank()) {
            return Map.of("RspCode", "97", "Message", "Missing Checksum");
        }
        String expectedHash = signVnpayParams(params);
        if (!expectedHash.equalsIgnoreCase(receivedHash)) {
            return Map.of("RspCode", "97", "Message", "Invalid Checksum");
        }

        Payment payment = paymentDao.findByTransactionRef(txnRef).orElse(null);
        if (payment == null) {
            return Map.of("RspCode", "01", "Message", "Order not found");
        }

        if (amountParam == null || amountParam.isBlank()) {
            return Map.of("RspCode", "04", "Message", "Invalid Amount");
        }
        try {
            long receivedAmount = Long.parseLong(amountParam);
            long expectedAmount = payment.getAmount().multiply(BigDecimal.valueOf(100)).longValue();
            if (receivedAmount != expectedAmount) {
                return Map.of("RspCode", "04", "Message", "Invalid Amount");
            }
        } catch (NumberFormatException ex) {
            return Map.of("RspCode", "04", "Message", "Invalid Amount");
        }

        Order order = orderDao.findById(payment.getOrderId()).orElse(null);
        if (order != null && ("CANCELLED".equalsIgnoreCase(order.getStatus()) || "REFUNDED".equalsIgnoreCase(order.getStatus()))) {
            return Map.of("RspCode", "02", "Message", "Order already cancelled or refunded");
        }

        if ("PAID".equalsIgnoreCase(payment.getStatus())) {
            return Map.of("RspCode", "02", "Message", "Order already confirmed");
        }

        if ("00".equals(responseCode)) {
            completePayment(payment, "00", bankCode, params.toString(), "SYSTEM_VNPAY");
            return Map.of("RspCode", "00", "Message", "Confirm Success", "orderCode", payment.getOrderCode());
        } else {
            paymentDao.markFailed(payment.getId(), "FAILED", responseCode, params.toString());
            return Map.of("RspCode", "00", "Message", "Payment Failed Recorded", "responseCode", responseCode != null ? responseCode : "99");
        }
    }

    @Transactional
    public PaymentResponse confirmMockPayment(Long orderId, Long requesterId, boolean isStaffOrAdmin) {
        if (!mockConfirmEnabled) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Chức năng xác nhận thanh toán giả lập đã bị tắt.");
        }
        Order order = orderDao.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng id=" + orderId));
        if (!isStaffOrAdmin && !order.getUserId().equals(requesterId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Bạn không có quyền xác nhận thanh toán đơn hàng này.");
        }
        if ("CANCELLED".equalsIgnoreCase(order.getStatus()) || "REFUNDED".equalsIgnoreCase(order.getStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Không thể xác nhận thanh toán cho đơn hàng đã hủy hoặc đã hoàn tiền.");
        }
        Payment payment = paymentDao.findByOrderId(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy giao dịch thanh toán."));

        if (!"PAID".equalsIgnoreCase(payment.getStatus())) {
            completePayment(payment, "00", payment.getBankCode() != null ? payment.getBankCode() : order.getPaymentMethod(), "MOCK_CONFIRM", "SYSTEM_PAYMENT");
        }
        Payment updated = paymentDao.findByOrderId(orderId).orElse(payment);
        return new PaymentResponse(updated, updated.getPaymentUrl(), null, "Xác nhận thanh toán thành công.");
    }

    public Payment getPaymentByOrderId(Long orderId, Long requesterId, boolean isStaffOrAdmin) {
        Order order = orderDao.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng id=" + orderId));
        if (!isStaffOrAdmin && !order.getUserId().equals(requesterId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Bạn không có quyền xem thông tin thanh toán này.");
        }
        return paymentDao.findByOrderId(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Chưa có thông tin thanh toán."));
    }

    private void completePayment(Payment payment, String responseCode, String bankCode, String rawPayload, String actor) {
        paymentDao.markPaid(payment.getId(), responseCode, bankCode, rawPayload);
        orderDao.updateOrderPaymentStatus(payment.getOrderId(), "PAID");
        orderDao.findById(payment.getOrderId()).ifPresent(order -> {
            if ("PENDING".equals(order.getStatus())) {
                orderDao.updateOrderStatus(order.getId(), "CONFIRMED");
                orderDao.insertStatusHistory(
                        order.getId(),
                        "PENDING",
                        "CONFIRMED",
                        "CONFIRM",
                        "Thanh toán thành công, đơn được xác nhận",
                        actor
                );
            }
        });
    }

    public String buildVnpayUrl(Order order, String txnRef, String returnUrl, String bankCode, String clientIp) {
        Map<String, String> vnpParams = new TreeMap<>();
        vnpParams.put("vnp_Version", "2.1.0");
        vnpParams.put("vnp_Command", "pay");
        vnpParams.put("vnp_TmnCode", tmnCode);
        long vnpAmount = order.getFinalAmount().multiply(BigDecimal.valueOf(100)).longValue();
        vnpParams.put("vnp_Amount", String.valueOf(vnpAmount));
        vnpParams.put("vnp_CurrCode", "VND");
        if (bankCode != null && !bankCode.isBlank()) {
            vnpParams.put("vnp_BankCode", bankCode.trim());
        }
        vnpParams.put("vnp_TxnRef", txnRef);
        vnpParams.put("vnp_OrderInfo", "Thanh toan don hang " + order.getOrderCode());
        vnpParams.put("vnp_OrderType", "other");
        vnpParams.put("vnp_Locale", "vn");
        vnpParams.put("vnp_ReturnUrl", returnUrl);
        vnpParams.put("vnp_IpAddr", clientIp != null && !clientIp.isBlank() ? clientIp : "127.0.0.1");

        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
        LocalDateTime now = LocalDateTime.now();
        vnpParams.put("vnp_CreateDate", now.format(fmt));
        vnpParams.put("vnp_ExpireDate", now.plusMinutes(15).format(fmt));

        StringBuilder query = new StringBuilder();
        StringBuilder hashData = new StringBuilder();
        for (Map.Entry<String, String> entry : vnpParams.entrySet()) {
            String key = entry.getKey();
            String val = entry.getValue();
            if (val != null && !val.isEmpty()) {
                if (hashData.length() > 0) {
                    hashData.append('&');
                    query.append('&');
                }
                String encodedVal = URLEncoder.encode(val, StandardCharsets.US_ASCII);
                hashData.append(key).append('=').append(encodedVal);
                query.append(URLEncoder.encode(key, StandardCharsets.US_ASCII)).append('=').append(encodedVal);
            }
        }
        String secureHash = hmacSha512(hashSecret, hashData.toString());
        return vnpayPayUrl + "?" + query + "&vnp_SecureHash=" + secureHash;
    }

    public String signVnpayParams(Map<String, String> params) {
        Map<String, String> sorted = new TreeMap<>(params);
        sorted.remove("vnp_SecureHash");
        sorted.remove("vnp_SecureHashType");
        StringBuilder hashData = new StringBuilder();
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                if (hashData.length() > 0) {
                    hashData.append('&');
                }
                hashData.append(entry.getKey())
                        .append('=')
                        .append(URLEncoder.encode(entry.getValue(), StandardCharsets.US_ASCII));
            }
        }
        return hmacSha512(hashSecret, hashData.toString());
    }

    private String hmacSha512(String key, String data) {
        try {
            Mac hmac512 = Mac.getInstance("HmacSHA512");
            SecretKeySpec secretKey = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA512");
            hmac512.init(secretKey);
            byte[] result = hmac512.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(2 * result.length);
            for (byte b : result) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Không thể ký HMAC-SHA512 cho VNPAY", e);
        }
    }
}
