package com.jvnc.order.client;

import com.jvnc.order.model.OrderItem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Component
public class InventoryStockClient {

    private final RestClient restClient;

    public InventoryStockClient(
            @Value("${app.inventory.base-url}") String baseUrl,
            @Value("${app.inventory.internal-api-key}") String apiKey
    ) {
        if (apiKey == null || apiKey.length() < 32) {
            throw new IllegalStateException(
                    "INTERNAL_API_KEY phải có ít nhất 32 ký tự"
            );
        }

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();

        JdkClientHttpRequestFactory requestFactory =
                new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(5));

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultHeader("X-Internal-Api-Key", apiKey)
                .build();
    }

    public void reserve(Long orderId, List<OrderItem> orderItems) {
        Map<Long, Integer> quantities = new TreeMap<>();

        for (OrderItem item : orderItems) {
            quantities.merge(
                    item.getProductId(),
                    item.getQuantity(),
                    Math::addExact
            );
        }

        List<ReservationItem> items = quantities.entrySet()
                .stream()
                .map(entry -> new ReservationItem(
                        entry.getKey(),
                        entry.getValue()
                ))
                .toList();

        restClient.post()
                .uri("/api/internal/stocks/reservations")
                .body(new ReserveRequest(orderId, items))
                .retrieve()
                .toBodilessEntity();
    }

    public void release(Long orderId) {
        restClient.post()
                .uri(
                        "/api/internal/stocks/reservations/{orderId}/release",
                        orderId
                )
                .retrieve()
                .toBodilessEntity();
    }

    public void commit(Long orderId) {
        restClient.post()
                .uri(
                        "/api/internal/stocks/reservations/{orderId}/commit",
                        orderId
                )
                .retrieve()
                .toBodilessEntity();
    }

    private record ReservationItem(Long productId, int quantity) {
    }

    private record ReserveRequest(
            Long orderId,
            List<ReservationItem> items
    ) {
    }
}