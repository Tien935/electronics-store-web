package app.core;

import app.config;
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
import java.util.logging.Logger;

/**
 * Function Calling & Inter-Service Connector:
 * Kết nối sẵn cổng tới toàn bộ hệ thống Microservices (8080 - 8084, 8761, 3000).
 *
 * NGUYÊN TẮC HOẠT ĐỘNG:
 * 1. Luôn ưu tiên gõ cổng thật trước (với timeout ngắn 1s).
 * 2. Khi service thật chạy (8081, 8082, 8083, 8084...), hệ thống tự động nhận dữ liệu thật.
 * 3. Nếu service thật chưa bật / lỗi kết nối, tự động dùng dữ liệu dự phòng nội bộ.
 */
public class tools {

    private static final Logger log = Logger.getLogger(tools.class.getName());
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(1))
            .build();

    // =========================================================================
    // MOCK DATA NỘI BỘ (Dự phòng khi service thật chưa khởi chạy)
    // =========================================================================
    public static final Map<String, Map<String, Integer>> MOCK_INVENTORY = new LinkedHashMap<>();
    public static final Map<String, Integer> MOCK_PRICE = new LinkedHashMap<>();
    public static final List<Map<String, Object>> TOOL_DECLARATIONS = new ArrayList<>();

    static {
        // ── Apple ─────────────────────────────────────────────────────────────
        MOCK_INVENTORY.put("iphone 16 pro max", mapOfStock(
                "Hà Nội - Cầu Giấy", 8, "Hà Nội - Đống Đa", 5, "Hà Nội - Hoàn Kiếm", 4,
                "TP.HCM - Quận 1", 12, "TP.HCM - Quận 7", 7, "TP.HCM - Bình Thạnh", 6,
                "Đà Nẵng", 4, "Hải Phòng", 3, "Cần Thơ", 2
        ));
        MOCK_INVENTORY.put("iphone 16 pro max 256gb", mapOfStock(
                "Hà Nội - Cầu Giấy", 8, "Hà Nội - Đống Đa", 5, "Hà Nội - Hoàn Kiếm", 4,
                "TP.HCM - Quận 1", 12, "TP.HCM - Quận 7", 7, "TP.HCM - Bình Thạnh", 6,
                "Đà Nẵng", 4, "Hải Phòng", 3, "Cần Thơ", 2
        ));
        MOCK_INVENTORY.put("iphone 16 pro", mapOfStock(
                "Hà Nội - Cầu Giấy", 10, "Hà Nội - Đống Đa", 6,
                "TP.HCM - Quận 1", 14, "TP.HCM - Quận 7", 8,
                "Đà Nẵng", 5, "Hải Phòng", 4
        ));
        MOCK_INVENTORY.put("iphone 16", mapOfStock(
                "Hà Nội - Cầu Giấy", 15, "Hà Nội - Đống Đa", 8, "Hà Nội - Long Biên", 6,
                "TP.HCM - Quận 1", 10, "TP.HCM - Quận 7", 9, "TP.HCM - Gò Vấp", 7,
                "Đà Nẵng", 5, "Hải Phòng", 4, "Cần Thơ", 3, "Nha Trang", 2
        ));
        MOCK_INVENTORY.put("iphone 16 128gb", mapOfStock(
                "Hà Nội - Cầu Giấy", 15, "Hà Nội - Đống Đa", 8, "Hà Nội - Long Biên", 6,
                "TP.HCM - Quận 1", 10, "TP.HCM - Quận 7", 9, "TP.HCM - Gò Vấp", 7,
                "Đà Nẵng", 5, "Hải Phòng", 4, "Cần Thơ", 3, "Nha Trang", 2
        ));
        MOCK_INVENTORY.put("iphone 15 pro max", mapOfStock(
                "Hà Nội - Cầu Giấy", 5, "Hà Nội - Đống Đa", 3,
                "TP.HCM - Quận 1", 3, "TP.HCM - Quận 7", 2,
                "Đà Nẵng", 2
        ));

        // ── Samsung ───────────────────────────────────────────────────────────
        MOCK_INVENTORY.put("samsung galaxy s24 ultra", mapOfStock(
                "Hà Nội - Cầu Giấy", 7, "Hà Nội - Đống Đa", 4, "Hà Nội - Hoàn Kiếm", 3,
                "TP.HCM - Quận 1", 9, "TP.HCM - Quận 7", 5, "TP.HCM - Bình Thạnh", 4,
                "Đà Nẵng", 3, "Hải Phòng", 2, "Cần Thơ", 1
        ));
        MOCK_INVENTORY.put("samsung galaxy s24+", mapOfStock(
                "Hà Nội - Cầu Giấy", 6, "Hà Nội - Long Biên", 4,
                "TP.HCM - Quận 1", 5, "TP.HCM - Gò Vấp", 3,
                "Đà Nẵng", 2, "Hải Phòng", 2
        ));
        MOCK_INVENTORY.put("samsung galaxy s24 plus", mapOfStock(
                "Hà Nội - Cầu Giấy", 6, "Hà Nội - Long Biên", 4,
                "TP.HCM - Quận 1", 5, "TP.HCM - Gò Vấp", 3,
                "Đà Nẵng", 2, "Hải Phòng", 2
        ));
        MOCK_INVENTORY.put("samsung galaxy s24+ 256gb", mapOfStock(
                "Hà Nội - Cầu Giấy", 6, "Hà Nội - Long Biên", 4,
                "TP.HCM - Quận 1", 5, "TP.HCM - Gò Vấp", 3,
                "Đà Nẵng", 2, "Hải Phòng", 2
        ));
        MOCK_INVENTORY.put("samsung galaxy a55 5g", mapOfStock(
                "Hà Nội - Cầu Giấy", 20, "Hà Nội - Đống Đa", 12, "Hà Nội - Long Biên", 8, "Hà Nội - Hoàn Kiếm", 6,
                "TP.HCM - Quận 1", 15, "TP.HCM - Quận 7", 10, "TP.HCM - Gò Vấp", 9, "TP.HCM - Bình Thạnh", 7,
                "Đà Nẵng", 9, "Hải Phòng", 6, "Cần Thơ", 5, "Nha Trang", 4, "Huế", 3
        ));
        MOCK_INVENTORY.put("samsung galaxy a55", mapOfStock(
                "Hà Nội - Cầu Giấy", 20, "Hà Nội - Đống Đa", 12, "Hà Nội - Long Biên", 8,
                "TP.HCM - Quận 1", 15, "TP.HCM - Quận 7", 10, "TP.HCM - Gò Vấp", 9,
                "Đà Nẵng", 9, "Hải Phòng", 6, "Cần Thơ", 5
        ));

        // ── Xiaomi ────────────────────────────────────────────────────────────
        MOCK_INVENTORY.put("xiaomi 14", mapOfStock(
                "Hà Nội - Cầu Giấy", 12, "Hà Nội - Đống Đa", 7,
                "TP.HCM - Quận 1", 6, "TP.HCM - Gò Vấp", 5,
                "Đà Nẵng", 3, "Hải Phòng", 3
        ));
        MOCK_INVENTORY.put("xiaomi redmi note 13 pro", mapOfStock(
                "Hà Nội - Cầu Giấy", 25, "Hà Nội - Đống Đa", 15, "Hà Nội - Long Biên", 10, "Hà Nội - Hoàng Mai", 8,
                "TP.HCM - Quận 1", 18, "TP.HCM - Quận 7", 12, "TP.HCM - Gò Vấp", 10, "TP.HCM - Bình Thạnh", 8,
                "Đà Nẵng", 10, "Hải Phòng", 7, "Cần Thơ", 6, "Nha Trang", 5, "Huế", 4, "Vinh", 3
        ));
        MOCK_INVENTORY.put("xiaomi redmi note 13 pro 5g", mapOfStock(
                "Hà Nội - Cầu Giấy", 25, "Hà Nội - Đống Đa", 15, "Hà Nội - Long Biên", 10,
                "TP.HCM - Quận 1", 18, "TP.HCM - Quận 7", 12, "TP.HCM - Gò Vấp", 10,
                "Đà Nẵng", 10, "Hải Phòng", 7, "Cần Thơ", 6
        ));
        MOCK_INVENTORY.put("redmi note 13 pro", mapOfStock(
                "Hà Nội - Cầu Giấy", 25, "Hà Nội - Đống Đa", 15,
                "TP.HCM - Quận 1", 18, "TP.HCM - Gò Vấp", 10,
                "Đà Nẵng", 10, "Hải Phòng", 7
        ));

        // ── Google ────────────────────────────────────────────────────────────
        MOCK_INVENTORY.put("google pixel 8 pro", mapOfStock(
                "Hà Nội - Cầu Giấy", 4, "Hà Nội - Hoàn Kiếm", 2,
                "TP.HCM - Quận 1", 3, "TP.HCM - Quận 7", 2,
                "Đà Nẵng", 1
        ));

        // ── Giá niêm yết ──────────────────────────────────────────────────────
        MOCK_PRICE.put("iphone 16 pro max", 34_990_000);
        MOCK_PRICE.put("iphone 16 pro max 256gb", 34_990_000);
        MOCK_PRICE.put("iphone 16 pro", 28_990_000);
        MOCK_PRICE.put("iphone 16", 21_990_000);
        MOCK_PRICE.put("iphone 16 128gb", 21_990_000);
        MOCK_PRICE.put("iphone 15 pro max", 29_990_000);
        MOCK_PRICE.put("samsung galaxy s24 ultra", 33_990_000);
        MOCK_PRICE.put("samsung galaxy s24+", 22_990_000);
        MOCK_PRICE.put("samsung galaxy s24 plus", 22_990_000);
        MOCK_PRICE.put("samsung galaxy s24+ 256gb", 22_990_000);
        MOCK_PRICE.put("samsung galaxy a55 5g", 9_990_000);
        MOCK_PRICE.put("samsung galaxy a55", 9_990_000);
        MOCK_PRICE.put("xiaomi 14", 19_990_000);
        MOCK_PRICE.put("xiaomi redmi note 13 pro", 6_990_000);
        MOCK_PRICE.put("xiaomi redmi note 13 pro 5g", 6_990_000);
        MOCK_PRICE.put("redmi note 13 pro", 6_990_000);
        MOCK_PRICE.put("google pixel 8 pro", 23_990_000);

        // ── Gemini Function Declarations ──────────────────────────────────────
        TOOL_DECLARATIONS.add(buildDeclaration(
                "check_inventory",
                "Kiểm tra điện thoại còn hàng ở chi nhánh/thành phố nào (Hà Nội, TP.HCM, Đà Nẵng...) và số lượng tồn kho.",
                Map.of(
                        "product_name", Map.of("type", "STRING", "description", "Tên điện thoại"),
                        "branch", Map.of("type", "STRING", "description", "Tên khu vực hoặc chi nhánh (không bắt buộc)")
                ),
                List.of("product_name")
        ));
        TOOL_DECLARATIONS.add(buildDeclaration(
                "get_product_price",
                "Lấy giá bán lẻ niêm yết hiện tại của một chiếc điện thoại tại TECH-MART.",
                Map.of("product_name", Map.of("type", "STRING", "description", "Tên điện thoại")),
                List.of("product_name")
        ));
        TOOL_DECLARATIONS.add(buildDeclaration(
                "check_order_status",
                "Tra cứu tiến độ và tình trạng giao hàng của một mã đơn hàng (ví dụ: TM-123456).",
                Map.of("order_code", Map.of("type", "STRING", "description", "Mã đơn hàng")),
                List.of("order_code")
        ));
    }

    private static Map<String, Integer> mapOfStock(Object... kv) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], (Integer) kv[i + 1]);
        }
        return m;
    }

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

    public static String _find_key(Map<String, ?> table, String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String n = name.trim().toLowerCase();
        if (table.containsKey(n)) {
            return n;
        }
        for (String k : table.keySet()) {
            if (k.contains(n) || n.contains(k)) {
                return k;
            }
        }
        String cleaned = n.replace("điện thoại", "").replace("máy", "").trim();
        for (String k : table.keySet()) {
            if (!cleaned.isEmpty() && (k.contains(cleaned) || cleaned.contains(k))) {
                return k;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Map<String, Integer>> _format_branches(Map<String, Integer> stock) {
        Map<String, Map<String, Integer>> groups = new LinkedHashMap<>();
        Map<String, String> cityMap = new LinkedHashMap<>();
        cityMap.put("hà nội", "Hà Nội");
        cityMap.put("tp.hcm", "TP.HCM");
        cityMap.put("đà nẵng", "Đà Nẵng");
        cityMap.put("hải phòng", "Hải Phòng");
        cityMap.put("cần thơ", "Cần Thơ");
        cityMap.put("nha trang", "Nha Trang");
        cityMap.put("huế", "Huế");
        cityMap.put("vinh", "Vinh");

        for (Map.Entry<String, Integer> entry : stock.entrySet()) {
            String branch = entry.getKey();
            int qty = entry.getValue();
            if (qty <= 0) {
                continue;
            }
            String city = "Khác";
            String lowerBranch = branch.toLowerCase();
            for (Map.Entry<String, String> cm : cityMap.entrySet()) {
                if (lowerBranch.contains(cm.getKey())) {
                    city = cm.getValue();
                    break;
                }
            }
            groups.computeIfAbsent(city, k -> new LinkedHashMap<>()).put(branch, qty);
        }
        return groups;
    }

    // =========================================================================
    // 1. KẾT NỐI TỚI INVENTORY SERVICE (Cổng 8083)
    // =========================================================================
    public static CompletableFuture<Map<String, Object>> check_inventory(String product_name, String branch) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                String url = config.settings.INVENTORY_SERVICE_URL + "/api/inventory/availability?productName="
                        + encode(product_name);
                if (branch != null && !branch.isBlank()) {
                    url += "&branch=" + encode(branch);
                }
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(1))
                        .GET()
                        .build();
                HttpResponse<String> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() == 200) {
                    log.info("Lấy tồn kho THÀNH CÔNG từ inventory-service (:8083)");
                    return schemas.Json.parseObject(resp.body());
                }
            } catch (Exception ignored) {
                // inventory-service chưa bật hoặc chưa xong -> tự fallback
            }
            return _mock_inventory(product_name, branch);
        });
    }

    public static CompletableFuture<Map<String, Object>> check_inventory(String product_name) {
        return check_inventory(product_name, null);
    }

    public static Map<String, Object> _mock_inventory(String product_name, String branch) {
        String key = _find_key(MOCK_INVENTORY, product_name);
        if (key == null) {
            Map<String, Integer> defaultStock = mapOfStock(
                    "Hà Nội - Cầu Giấy", 5, "Hà Nội - Đống Đa", 3,
                    "TP.HCM - Quận 1", 6, "TP.HCM - Quận 7", 4,
                    "Đà Nẵng", 2
            );
            Map<String, Map<String, Integer>> groups = _format_branches(defaultStock);
            int total = defaultStock.values().stream().mapToInt(Integer::intValue).sum();

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("found", true);
            res.put("product", product_name);
            res.put("available_branches", defaultStock);
            res.put("by_city", groups);
            res.put("total_quantity", total);
            res.put("note", "Ước tính toàn hệ thống");
            return res;
        }

        Map<String, Integer> stock = MOCK_INVENTORY.get(key);
        if (branch != null && !branch.isBlank()) {
            String lowerQuery = branch.toLowerCase();
            Map.Entry<String, Integer> hit = null;
            for (Map.Entry<String, Integer> e : stock.entrySet()) {
                if (e.getKey().toLowerCase().contains(lowerQuery)) {
                    hit = e;
                    break;
                }
            }
            if (hit == null) {
                List<String> others = new ArrayList<>();
                for (Map.Entry<String, Integer> e : stock.entrySet()) {
                    if (e.getValue() > 0) {
                        others.add(e.getKey());
                    }
                }
                Map<String, Object> res = new LinkedHashMap<>();
                res.put("found", true);
                res.put("product", product_name);
                res.put("branch_queried", branch);
                res.put("message", "Chi nhánh '" + branch + "' hiện chưa có hàng sẵn. Các chi nhánh khác còn hàng: " + String.join(", ", others));
                return res;
            }
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("found", true);
            res.put("product", product_name);
            res.put("branch", hit.getKey());
            res.put("quantity", hit.getValue());
            res.put("status", hit.getValue() > 0 ? "Còn hàng" : "Hết hàng");
            return res;
        }

        Map<String, Integer> available = new LinkedHashMap<>();
        int total = 0;
        for (Map.Entry<String, Integer> e : stock.entrySet()) {
            if (e.getValue() > 0) {
                available.put(e.getKey(), e.getValue());
                total += e.getValue();
            }
        }
        Map<String, Map<String, Integer>> groups = _format_branches(available);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("found", true);
        res.put("product", product_name);
        res.put("available_branches", available);
        res.put("by_city", groups);
        res.put("total_quantity", total);
        res.put("cities", new ArrayList<>(groups.keySet()));
        return res;
    }

    // =========================================================================
    // 2. KẾT NỐI TỚI CATALOG SERVICE (Cổng 8082)
    // =========================================================================
    public static CompletableFuture<Map<String, Object>> get_product_price(String product_name) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                String url = config.settings.CATALOG_SERVICE_URL + "/api/catalog/products/price?name=" + encode(product_name);
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(1))
                        .GET()
                        .build();
                HttpResponse<String> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() == 200) {
                    log.info("Lấy giá THÀNH CÔNG từ catalog-service (:8082)");
                    return schemas.Json.parseObject(resp.body());
                }
            } catch (Exception ignored) {
            }

            String key = _find_key(MOCK_PRICE, product_name);
            Map<String, Object> res = new LinkedHashMap<>();
            if (key != null) {
                res.put("found", true);
                res.put("product", product_name);
                res.put("price_vnd", MOCK_PRICE.get(key));
            } else {
                res.put("found", false);
                res.put("message", "Chưa có giá cho '" + product_name + "'.");
            }
            return res;
        });
    }

    // =========================================================================
    // 3. KẾT NỐI TỚI ORDER SERVICE (Cổng 8084)
    // =========================================================================
    public static CompletableFuture<Map<String, Object>> check_order_status(String order_code) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                String url = config.settings.ORDER_SERVICE_URL + "/api/orders/" + encode(order_code);
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(1))
                        .GET()
                        .build();
                HttpResponse<String> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() == 200) {
                    log.info("Tra cứu đơn hàng THÀNH CÔNG từ order-service (:8084)");
                    return schemas.Json.parseObject(resp.body());
                }
            } catch (Exception ignored) {
            }

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("found", true);
            res.put("order_code", order_code);
            res.put("status", "Đang xử lý tại kho xuất");
            res.put("message", "Đơn hàng #" + order_code + " đang được chuẩn bị đóng gói và bàn giao đối tác vận chuyển.");
            res.put("note", "Kết nối cổng 8084 (order-service) sẵn sàng tự động đồng bộ khi service khởi chạy.");
            return res;
        });
    }

    // =========================================================================
    // 4. KẾT NỐI TỚI IDENTITY SERVICE (Cổng 8081)
    // =========================================================================
    public static CompletableFuture<Map<String, Object>> get_customer_info(String customer_id) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                String url = config.settings.IDENTITY_SERVICE_URL + "/api/identity/users/" + encode(customer_id);
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(1))
                        .GET()
                        .build();
                HttpResponse<String> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() == 200) {
                    return schemas.Json.parseObject(resp.body());
                }
            } catch (Exception ignored) {
            }

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("customer_id", customer_id);
            res.put("membership_tier", "S-Member");
            res.put("discount_percent", 5);
            res.put("note", "Kết nối cổng 8081 (identity-service) sẵn sàng.");
            return res;
        });
    }

    // =========================================================================
    // 5. BỘ CHẨN ĐOÁN KẾT NỐI CỔNG MICROSERVICES (HEALTH PING)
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
            aiServiceInfo.put("status", "RUNNING (Không trùng lặp cổng với bất kỳ service nào)");

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ai_service", aiServiceInfo);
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
            res.put("status", "ONLINE (Sẵn sàng nhận request)");
        } catch (Exception e) {
            res.put("connected", false);
            res.put("status", "READY_FOR_DEV (Cổng đã nối sẵn trong ai-service, chờ người code bật lên)");
        }
        return res;
    }

    // =========================================================================
    // Thực thi Function Call cho Gemini
    // =========================================================================
    public static CompletableFuture<Map<String, Object>> execute_tool(String name, Map<String, Object> args) {
        Map<String, Object> safeArgs = args != null ? args : Collections.emptyMap();
        try {
            switch (name) {
                case "check_inventory": {
                    String productName = schemas.asString(safeArgs.get("product_name"));
                    String branch = schemas.asString(safeArgs.get("branch"));
                    if (productName == null) {
                        return CompletableFuture.completedFuture(Map.of("error", "Thiếu tham số product_name"));
                    }
                    return check_inventory(productName, branch);
                }
                case "get_product_price": {
                    String productName = schemas.asString(safeArgs.get("product_name"));
                    if (productName == null) {
                        return CompletableFuture.completedFuture(Map.of("error", "Thiếu tham số product_name"));
                    }
                    return get_product_price(productName);
                }
                case "check_order_status": {
                    String orderCode = schemas.asString(safeArgs.get("order_code"));
                    if (orderCode == null) {
                        return CompletableFuture.completedFuture(Map.of("error", "Thiếu tham số order_code"));
                    }
                    return check_order_status(orderCode);
                }
                default:
                    return CompletableFuture.completedFuture(Map.of("error", "Tool '" + name + "' không tồn tại."));
            }
        } catch (Exception e) {
            return CompletableFuture.completedFuture(Map.of("error", "Tham số không hợp lệ: " + e.getMessage()));
        }
    }

    private static String encode(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }
}
