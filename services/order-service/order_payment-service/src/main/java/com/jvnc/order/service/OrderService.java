package com.jvnc.order.service;

import com.jvnc.order.dao.OrderDao;
import com.jvnc.order.dao.PaymentDao;
import com.jvnc.order.dao.VoucherDao;
import com.jvnc.order.dto.*;
import com.jvnc.order.exception.ApiException;
import com.jvnc.order.model.Order;
import com.jvnc.order.model.OrderItem;
import com.jvnc.order.model.Payment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class OrderService {

    private static final Set<String> VALID_PAYMENT_METHODS = Set.of("COD", "QR", "VNPAY", "MOMO");
    private static final Set<String> VALID_ORDER_STATUSES = Set.of(
            "PENDING", "CONFIRMED", "PROCESSING", "SHIPPING", "DELIVERED", "CANCELLED", "REFUNDED"
    );
    private static final Map<String, Set<String>> ALLOWED_STATUS_TRANSITIONS = Map.of(
            "PENDING", Set.of("CONFIRMED", "PROCESSING", "CANCELLED"),
            "CONFIRMED", Set.of("PROCESSING", "SHIPPING", "CANCELLED"),
            "PROCESSING", Set.of("SHIPPING", "CANCELLED"),
            "SHIPPING", Set.of("DELIVERED", "CANCELLED"),
            "DELIVERED", Set.of("REFUNDED"),
            "CANCELLED", Set.of(),
            "REFUNDED", Set.of()
    );

    private final OrderDao orderDao;
    private final VoucherDao voucherDao;
    private final PaymentDao paymentDao;
    private final VoucherService voucherService;

    public OrderService(OrderDao orderDao, VoucherDao voucherDao, PaymentDao paymentDao, VoucherService voucherService) {
        this.orderDao = orderDao;
        this.voucherDao = voucherDao;
        this.paymentDao = paymentDao;
        this.voucherService = voucherService;
    }

    @Transactional
    public OrderDetailResponse createOrder(Long userId, CreateOrderRequest request) {
        String paymentMethod = request.paymentMethod().trim().toUpperCase(Locale.ROOT);
        if (!VALID_PAYMENT_METHODS.contains(paymentMethod)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Phương thức thanh toán không hợp lệ: " + paymentMethod);
        }

        BigDecimal totalAmount = BigDecimal.ZERO;
        for (OrderItemRequest item : request.items()) {
            BigDecimal lineTotal = item.unitPrice().multiply(BigDecimal.valueOf(item.quantity()));
            totalAmount = totalAmount.add(lineTotal);
        }

        String appliedVoucherCode = null;
        BigDecimal discountAmount = BigDecimal.ZERO;
        if (request.voucherCode() != null && !request.voucherCode().isBlank()) {
            VoucherValidationResponse validation = voucherService.validateVoucher(request.voucherCode(), totalAmount, userId);
            if (!validation.valid()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, validation.message());
            }
            appliedVoucherCode = validation.voucher().getCode();
            int updated = voucherDao.incrementUsedCountIfAvailable(appliedVoucherCode);
            if (updated == 0) {
                throw new ApiException(HttpStatus.CONFLICT, "Mã khuyến mãi vừa hết lượt sử dụng.");
            }
            discountAmount = validation.discountAmount();
        }

        BigDecimal finalAmount = totalAmount.subtract(discountAmount).max(BigDecimal.ZERO);
        String orderCode = generateOrderCode();

        Order order = new Order();
        order.setOrderCode(orderCode);
        order.setUserId(userId);
        order.setCustomerName(request.customerName().trim());
        order.setCustomerPhone(request.customerPhone().trim());
        order.setCustomerEmail(request.customerEmail() != null ? request.customerEmail().trim() : null);
        order.setShippingAddress(request.shippingAddress().trim());
        order.setStatus("PENDING");
        order.setPaymentMethod(paymentMethod);
        order.setPaymentStatus("UNPAID");
        order.setVoucherCode(appliedVoucherCode);
        order.setTotalAmount(totalAmount);
        order.setDiscountAmount(discountAmount);
        order.setFinalAmount(finalAmount);
        order.setNote(request.note() != null ? request.note().trim() : null);

        Long orderId = orderDao.insertOrder(order);

        for (OrderItemRequest itemReq : request.items()) {
            OrderItem item = new OrderItem();
            item.setOrderId(orderId);
            item.setProductId(itemReq.productId());
            String sku = itemReq.sku() != null && !itemReq.sku().isBlank() ? itemReq.sku().trim() : "SKU-" + itemReq.productId();
            String productCode = itemReq.productCode() != null && !itemReq.productCode().isBlank()
                    ? itemReq.productCode().trim()
                    : sku;
            item.setProductCode(productCode);
            item.setSku(sku);
            item.setProductName(itemReq.productName().trim());
            item.setProductImage(itemReq.productImage());
            item.setVariantName(itemReq.variantName());
            item.setUnitPrice(itemReq.unitPrice());
            item.setQuantity(itemReq.quantity());
            item.setTotalPrice(itemReq.unitPrice().multiply(BigDecimal.valueOf(itemReq.quantity())));
            orderDao.insertOrderItem(item);
        }

        orderDao.insertStatusHistory(
                orderId,
                null,
                "PENDING",
                "CREATE_ORDER",
                "Khởi tạo đơn hàng thành công (" + paymentMethod + ")",
                "CUSTOMER_" + userId
        );

        Payment payment = new Payment();
        payment.setOrderId(orderId);
        payment.setOrderCode(orderCode);
        payment.setPaymentMethod(paymentMethod);
        payment.setTransactionRef("TXN-" + orderCode + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT));
        payment.setAmount(finalAmount);
        payment.setStatus("UNPAID");
        paymentDao.insert(payment);

        return buildOrderDetail(orderId);
    }

    public List<Order> getMyOrders(Long userId) {
        return orderDao.findByUserId(userId);
    }

    public List<Order> getAllOrders(String status, String keyword) {
        return orderDao.findAll(status, keyword);
    }

    public OrderDetailResponse getOrderDetail(Long orderId, Long requesterId, boolean isStaffOrAdmin) {
        Order order = orderDao.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng id=" + orderId));
        if (!isStaffOrAdmin && !order.getUserId().equals(requesterId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Bạn không có quyền xem đơn hàng này.");
        }
        return buildOrderDetail(orderId);
    }

    public OrderDetailResponse getOrderByCode(String orderCode, Long requesterId, boolean isStaffOrAdmin) {
        Order order = orderDao.findByOrderCode(orderCode)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng " + orderCode));
        if (!isStaffOrAdmin && !order.getUserId().equals(requesterId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Bạn không có quyền xem đơn hàng này.");
        }
        return buildOrderDetail(order.getId());
    }

    @Transactional
    public OrderDetailResponse cancelOrder(Long orderId, Long requesterId, boolean isStaffOrAdmin, String reason) {
        Order order = orderDao.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng id=" + orderId));
        if (!isStaffOrAdmin && !order.getUserId().equals(requesterId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Bạn không có quyền hủy đơn hàng này.");
        }
        if (!"PENDING".equals(order.getStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Chỉ có thể hủy đơn hàng đang ở trạng thái Chờ xác nhận (PENDING).");
        }
        orderDao.updateOrderStatus(orderId, "CANCELLED");
        if (order.getVoucherCode() != null && !order.getVoucherCode().isBlank()) {
            voucherDao.decrementUsedCount(order.getVoucherCode());
        }
        orderDao.insertStatusHistory(
                orderId,
                order.getStatus(),
                "CANCELLED",
                "CANCEL_ORDER",
                reason != null && !reason.isBlank() ? reason.trim() : "Khách hàng hủy đơn",
                isStaffOrAdmin ? "STAFF" : "CUSTOMER_" + requesterId
        );
        return buildOrderDetail(orderId);
    }

    @Transactional
    public OrderDetailResponse updateOrderStatus(Long orderId, UpdateOrderStatusRequest request, String actor) {
        Order order = orderDao.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng id=" + orderId));
        String nextStatus = request.status().trim().toUpperCase(Locale.ROOT);
        if (!VALID_ORDER_STATUSES.contains(nextStatus)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Trạng thái không hợp lệ: " + nextStatus);
        }

        String prevStatus = order.getStatus();
        if (!nextStatus.equals(prevStatus)) {
            Set<String> allowedNext = ALLOWED_STATUS_TRANSITIONS.getOrDefault(prevStatus, Set.of());
            if (!allowedNext.contains(nextStatus)) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "Không thể chuyển trạng thái đơn hàng từ " + prevStatus + " sang " + nextStatus
                );
            }
        }

        if (request.itemImeis() != null && !request.itemImeis().isEmpty()) {
            for (Map.Entry<Long, String> entry : request.itemImeis().entrySet()) {
                orderDao.updateItemImei(orderId, entry.getKey(), entry.getValue());
            }
        }

        orderDao.updateOrderStatus(orderId, nextStatus);
        if ("DELIVERED".equals(nextStatus) && "COD".equalsIgnoreCase(order.getPaymentMethod()) && !"PAID".equals(order.getPaymentStatus())) {
            orderDao.updateOrderPaymentStatus(orderId, "PAID");
            paymentDao.findByOrderId(orderId).ifPresent(p -> paymentDao.markPaid(p.getId(), "COD_DELIVERED", "COD", "Collected on delivery"));
        }
        if ("REFUNDED".equals(nextStatus) && "PAID".equalsIgnoreCase(order.getPaymentStatus())) {
            orderDao.updateOrderPaymentStatus(orderId, "REFUNDED");
        }
        if ("CANCELLED".equals(nextStatus) && !"CANCELLED".equals(prevStatus) && order.getVoucherCode() != null) {
            voucherDao.decrementUsedCount(order.getVoucherCode());
        }

        orderDao.insertStatusHistory(
                orderId,
                prevStatus,
                nextStatus,
                "UPDATE_STATUS_" + nextStatus,
                request.reason() != null && !request.reason().isBlank() ? request.reason().trim() : "Cập nhật trạng thái đơn hàng",
                actor
        );
        return buildOrderDetail(orderId);
    }

    private OrderDetailResponse buildOrderDetail(Long orderId) {
        Order order = orderDao.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy đơn hàng id=" + orderId));
        return new OrderDetailResponse(
                order,
                orderDao.findItemsByOrderId(orderId),
                orderDao.findHistoryByOrderId(orderId),
                paymentDao.findByOrderId(orderId).orElse(null)
        );
    }

    private String generateOrderCode() {
        String datePart = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        String randomPart = UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);
        return "ORD-" + datePart + "-" + randomPart;
    }
}
