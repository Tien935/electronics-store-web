package com.jvnc.order.dto;

import com.jvnc.order.model.Order;
import com.jvnc.order.model.OrderItem;
import com.jvnc.order.model.OrderStatusHistory;
import com.jvnc.order.model.Payment;

import java.util.List;

public record OrderDetailResponse(
        Order order,
        List<OrderItem> items,
        List<OrderStatusHistory> history,
        Payment payment
) {}
