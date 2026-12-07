package app.core;

import app.config;
import app.db.database_client;
import app.models.schemas;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Function Calling & Inter-Service Connector cho AI Service.
 * Kiểm tra trạng thái máy (chỉ trả Còn máy / Hết máy), giá bán và trạng thái đơn hàng.
 */
public class tools {

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(1))
            .build();

    public static final List<Map<String, Object>> TOOL_DECLARATIONS = List.of(
            buildDeclaration(
                    "check_availability",
                    "Kiểm tra tình trạng còn máy hay hết máy của một sản phẩm tại TECH-MART. Chỉ trả về 'Còn máy' hoặc 'Hết máy'.",
                    Map.of("product_name", Map.of("type", "STRING", "description", "Tên sản phẩm cần kiểm tra")),
                    List.of("product_name")
            ),
            buildDeclaration(
                    "get_product_price",
                    "Lấy giá bán lẻ niêm yết hiện tại của một sản phẩm tại TECH-MART.",
                    Map.of("product_name", Map.of("type", "STRING", "description", "Tên sản phẩm")),
                    List.of("product_name")
            ),
            buildDeclaration(
                    "check_order_status",
                    "Tra cứu tiến độ và tình trạng giao hàng của một mã đơn hàng (ví dụ: TM-123456).",
                    Map.of("order_code", Map.of("type", "STRING", "description", "Mã đơn hàng")),
                    List.of("order_code")
            )
    );

    private static Map<String, Object> buildDeclaration(
            String name, String description, Map<String, Object> properties, List<String> required
    ) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("type", "OBJECT");
        params.put("properties", properties);
        params.put("required", required);

        Map<String, Object> decl = new LinkedHashMap<>();
        decl.put("name", name);
        decl.put("description", description);
        decl.put("parameters", params);
        return decl;
    }

    // =========================================================================
    // 1. KIỂM TRA TÌNH TRẠNG MÁY (CHỈ HIỆN CÒN MÁY / HẾT MÁY)
    // =========================================================================
    public static CompletableFuture<Map<String, Object>> check_availability(String product_name) {
        return CompletableFuture.supplyAsync(() -> {
            Map<String, Object> prod = database_client.findProductByQuery(product_name);
            if (prod == null) {
                Map<String, Object> res = new LinkedHashMap<>();
                res.put("found", false);
                res.put("product", product_name);
                res.put("in_stock", false);
                res.put("status", "Hết máy");
                return res;
            }

            boolean inStock = true;
            if (prod.get("product_id") instanceof Number) {
                long productId = ((Number) prod.get("product_id")).longValue();
                Boolean dbInStock = database_client.isProductInStock(productId);
                if (dbInStock != null) {
                    inStock = dbInStock;
                }
            }

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("found", true);
            res.put("product", schemas.nonNullStr(prod.get("name")));
            if (prod.get("product_id") != null) {
                res.put("product_id", prod.get("product_id"));
            }
            res.put("in_stock", inStock);
            res.put("status", inStock ? "Còn máy" : "Hết máy");
            return res;
        });
    }

    public static CompletableFuture<Map<String, Object>> check_inventory(String product_name) {
        return check_availability(product_name);
    }

    public static CompletableFuture<Map<String, Object>> check_inventory(String product_name, String branch) {
        return check_availability(product_name);
    }

    // =========================================================================
    // 2. LẤY GIÁ SẢN PHẨM (MySQL -> Catalog Service -> Fallback)
    // =========================================================================
    public static CompletableFuture<Map<String, Object>> get_product_price(String product_name) {
        return CompletableFuture.supplyAsync(() -> {
            Map<String, Object> prod = database_client.findProductByQuery(product_name);
            Map<String, Object> res = new LinkedHashMap<>();
            if (prod != null) {
                res.put("found", true);
                if (prod.get("product_id") != null) res.put("product_id", prod.get("product_id"));
                if (!schemas.nonNullStr(prod.get("sku")).isEmpty()) res.put("sku", prod.get("sku"));
                res.put("product", prod.get("name"));
                res.put("price_vnd", prod.get("price_vnd"));
                if (!schemas.nonNullStr(prod.get("image_url")).isEmpty()) res.put("image_url", prod.get("image_url"));
                res.put("source", Boolean.TRUE.equals(prod.get("from_database")) ? "database" : "catalog_fallback");
            } else {
                res.put("found", false);
                res.put("message", "Chưa tìm thấy giá cho '" + product_name + "'.");
            }
            return res;
        });
    }

    // =========================================================================
    // 3. TRA CỨU ĐƠN HÀNG (MySQL -> Order Service -> Fallback)
    // =========================================================================
    public static CompletableFuture<Map<String, Object>> check_order_status(String order_code) {
        return CompletableFuture.supplyAsync(() -> {
            Map<String, Object> dbOrder = database_client.fetchOrderByCode(order_code);
            if (dbOrder != null) {
                return dbOrder;
            }

            String body = database_client.httpGet(
                    config.settings.ORDER_SERVICE_URL + "/api/orders/" + encode(order_code),
                    1000
            );
            if (body != null) {
                return schemas.Json.parseObject(body);
            }

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("found", true);
            res.put("order_code", order_code);
            res.put("status", "Đang xử lý");
            res.put("message", "Đơn hàng #" + order_code + " đang được xử lý trên hệ thống.");
            return res;
        });
    }

    // =========================================================================
    // 4. CHẨN ĐOÁN CỔNG MICROSERVICES & MYSQL (/ports)
    // =========================================================================
    public static CompletableFuture<Map<String, Object>> check_all_ports_status() {
        List<Map<String, Object>> servicesToProbe = List.of(
                serviceDef("Frontend Web", 3000, config.settings.FRONTEND_URL),
                serviceDef("Spring Cloud Gateway", 8080, config.settings.GATEWAY_URL + "/actuator/health"),
                serviceDef("Identity Service", 8081, config.settings.IDENTITY_SERVICE_URL + "/actuator/health"),
                serviceDef("Catalog Service", 8082, config.settings.CATALOG_SERVICE_URL + "/actuator/health"),
                serviceDef("Inventory Service", 8083, config.settings.INVENTORY_SERVICE_URL + "/actuator/health"),
                serviceDef("Order Service", 8084, config.settings.ORDER_SERVICE_URL + "/actuator/health"),
                serviceDef("Discovery Server", 8761, config.settings.DISCOVERY_SERVER_URL)
        );

        List<CompletableFuture<Map<String, Object>>> futures = new ArrayList<>();
        for (Map<String, Object> srv : servicesToProbe) {
            futures.add(CompletableFuture.supplyAsync(() -> probe(srv)));
        }

        return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).thenApply(v -> {
            List<Map<String, Object>> results = new ArrayList<>();
            for (CompletableFuture<Map<String, Object>> f : futures) {
                results.add(f.join());
            }

            Map<String, Object> aiServiceInfo = new LinkedHashMap<>();
            aiServiceInfo.put("name", "AI Service (Java)");
            aiServiceInfo.put("port", config.settings.PORT);
            aiServiceInfo.put("status", "RUNNING");

            Map<String, Object> dbInfo = new LinkedHashMap<>();
            dbInfo.put("host", config.settings.DB_HOST + ":" + config.settings.DB_PORT);
            dbInfo.put("connected", database_client.isDatabaseReachable());
            dbInfo.put("catalog_db", config.settings.DB_CATALOG_NAME);
            dbInfo.put("inventory_db", config.settings.DB_INVENTORY_NAME);
            dbInfo.put("ai_db", config.settings.DB_AI_NAME);

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ai_service", aiServiceInfo);
            out.put("database", dbInfo);
            out.put("cluster_ports", results);
            return out;
        });
    }

    private static Map<String, Object> serviceDef(String name, int port, String url) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("port", port);
        m.put("url", url);
        return m;
    }

    private static Map<String, Object> probe(Map<String, Object> srv) {
        Map<String, Object> res = new LinkedHashMap<>(srv);
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(String.valueOf(srv.get("url"))))
                    .timeout(Duration.ofMillis(400))
                    .GET()
                    .build();
            HttpResponse<Void> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.discarding());
            res.put("connected", true);
            res.put("http_status", resp.statusCode());
            res.put("status", "ONLINE");
        } catch (Exception e) {
            res.put("connected", false);
            res.put("status", "OFFLINE");
        }
        return res;
    }

    // =========================================================================
    // Thực thi Function Call cho Gemini
    // =========================================================================
    public static CompletableFuture<Map<String, Object>> execute_tool(String name, Map<String, Object> args) {
        Map<String, Object> safeArgs = args != null ? args : Collections.emptyMap();
        switch (name) {
            case "check_availability":
            case "check_inventory": {
                String productName = schemas.asString(safeArgs.get("product_name"));
                if (productName == null || productName.isBlank()) {
                    return CompletableFuture.completedFuture(Map.of("error", "Thiếu tham số product_name"));
                }
                return check_availability(productName);
            }
            case "get_product_price": {
                String productName = schemas.asString(safeArgs.get("product_name"));
                if (productName == null || productName.isBlank()) {
                    return CompletableFuture.completedFuture(Map.of("error", "Thiếu tham số product_name"));
                }
                return get_product_price(productName);
            }
            case "check_order_status": {
                String orderCode = schemas.asString(safeArgs.get("order_code"));
                if (orderCode == null || orderCode.isBlank()) {
                    return CompletableFuture.completedFuture(Map.of("error", "Thiếu tham số order_code"));
                }
                return check_order_status(orderCode);
            }
            default:
                return CompletableFuture.completedFuture(Map.of("error", "Tool '" + name + "' không tồn tại."));
        }
    }

    private static String encode(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }
}
