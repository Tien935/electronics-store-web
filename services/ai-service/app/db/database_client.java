package app.db;

import app.config;
import app.models.schemas;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Kết nối MySQL cho AI Service:
 * - Đọc sản phẩm thực tế từ electronics_catalog_db (fallback catalog-service :8082 -> phones_spec.json)
 * - Đọc tồn kho thực tế từ electronics_inventory_db (fallback inventory-service :8083 -> mock)
 * - Lưu phiên trò chuyện (TTL 5 phút) & feedback vào electronics_ai_db
 */
public class database_client {

    private static final Logger log = Logger.getLogger(database_client.class.getName());
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(1200))
            .build();

    private static volatile boolean driverChecked = false;
    private static volatile boolean driverAvailable = false;
    private static volatile boolean aiSchemaReady = false;

    private static final long CATALOG_CACHE_TTL_MS = 15_000L;
    private static final long FALLBACK_CACHE_TTL_MS = 3_000L;
    private static volatile long catalogCacheTimestamp = 0L;
    private static volatile boolean catalogCacheFromDb = false;
    private static volatile List<Map<String, Object>> catalogCache = Collections.emptyList();

    private static synchronized void ensureDriver() {
        if (driverChecked) {
            return;
        }
        driverChecked = true;
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
            driverAvailable = true;
            return;
        } catch (ClassNotFoundException ignored) {
        }

        // Tự động nạp mysql-connector-j JAR từ thư mục lib/ nếu chưa thêm vào classpath
        try {
            Path libDir = config.BASE_DIR.resolve("lib");
            if (Files.isDirectory(libDir)) {
                try (Stream<Path> files = Files.list(libDir)) {
                    Path jarPath = files
                            .filter(p -> p.getFileName().toString().endsWith(".jar"))
                            .filter(p -> p.getFileName().toString().contains("mysql"))
                            .findFirst()
                            .orElse(null);
                    if (jarPath != null) {
                        URLClassLoader loader = new URLClassLoader(
                                new URL[]{jarPath.toUri().toURL()},
                                database_client.class.getClassLoader()
                        );
                        Driver drv = (Driver) Class.forName("com.mysql.cj.jdbc.Driver", true, loader)
                                .getDeclaredConstructor()
                                .newInstance();
                        DriverManager.registerDriver(new DriverShim(drv));
                        driverAvailable = true;
                        log.info("Đã nạp MySQL JDBC driver từ " + jarPath.getFileName());
                        return;
                    }
                }
            }
        } catch (Exception e) {
            log.warning("Không thể nạp MySQL JDBC driver từ lib/: " + e.getMessage());
        }
        driverAvailable = false;
    }

    private static Connection openConnection(String dbName) throws SQLException {
        if (!config.settings.DB_ENABLED) {
            throw new SQLException("DB_ENABLED=false");
        }
        ensureDriver();
        if (!driverAvailable) {
            throw new SQLException("MySQL JDBC driver chưa sẵn sàng");
        }
        String host = config.settings.DB_HOST;
        int port = config.settings.DB_PORT;
        String dbPart = (dbName == null || dbName.isBlank()) ? "" : "/" + dbName;
        String url = "jdbc:mysql://" + host + ":" + port + dbPart
                + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Ho_Chi_Minh"
                + "&characterEncoding=UTF-8&connectTimeout=1500&socketTimeout=3000";
        return DriverManager.getConnection(url, config.settings.DB_USER, config.settings.DB_PASSWORD);
    }

    public static boolean isDatabaseReachable() {
        try (Connection conn = openConnection(null);
             Statement st = conn.createStatement()) {
            st.execute("SELECT 1");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static synchronized boolean ensureAiSchema() {
        if (aiSchemaReady) {
            return true;
        }
        String aiDb = config.settings.DB_AI_NAME;
        try (Connection conn = openConnection(null);
             Statement st = conn.createStatement()) {
            st.execute("CREATE DATABASE IF NOT EXISTS `" + aiDb + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        } catch (Exception e) {
            log.fine("Không khởi tạo được database " + aiDb + ": " + e.getMessage());
            return false;
        }

        try (Connection conn = openConnection(aiDb);
             Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS chat_sessions (
                        id BIGINT PRIMARY KEY AUTO_INCREMENT,
                        session_key VARCHAR(100) NOT NULL UNIQUE,
                        created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        last_activity_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        expires_at DATETIME NOT NULL,
                        status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS chat_messages (
                        id BIGINT PRIMARY KEY AUTO_INCREMENT,
                        session_id BIGINT NOT NULL,
                        role VARCHAR(20) NOT NULL,
                        content TEXT NOT NULL,
                        sources_json TEXT,
                        created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        CONSTRAINT fk_chat_messages_session
                            FOREIGN KEY (session_id) REFERENCES chat_sessions(id)
                                ON DELETE CASCADE
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS advisor_feedback (
                        id BIGINT PRIMARY KEY AUTO_INCREMENT,
                        product_id VARCHAR(100) NOT NULL,
                        verdict VARCHAR(20) NOT NULL,
                        answers_json TEXT,
                        comment VARCHAR(500),
                        created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            aiSchemaReady = true;
            log.info("Đã kết nối và sẵn sàng schema AI database: " + aiDb);
            return true;
        } catch (Exception e) {
            log.warning("Không tạo được bảng trong " + aiDb + ": " + e.getMessage());
            return false;
        }
    }

    // =========================================================================
    // 1. CATALOG PRODUCTS (MySQL electronics_catalog_db -> HTTP :8082 -> JSON)
    // =========================================================================
    public static List<Map<String, Object>> loadAllProducts() {
        long now = System.currentTimeMillis();
        long ttl = catalogCacheFromDb ? CATALOG_CACHE_TTL_MS : FALLBACK_CACHE_TTL_MS;
        if (!catalogCache.isEmpty() && (now - catalogCacheTimestamp) < ttl) {
            return catalogCache;
        }

        List<Map<String, Object>> specs = loadLocalSpecs();
        List<Map<String, Object>> dbProducts = fetchProductsFromMysql(specs);
        if (dbProducts.isEmpty()) {
            dbProducts = fetchProductsFromCatalogService(specs);
        }

        if (!dbProducts.isEmpty()) {
            catalogCache = Collections.unmodifiableList(dbProducts);
            catalogCacheFromDb = true;
            catalogCacheTimestamp = now;
            return catalogCache;
        }

        if (!specs.isEmpty()) {
            catalogCache = Collections.unmodifiableList(specs);
            catalogCacheFromDb = false;
            catalogCacheTimestamp = now;
        }
        return specs;
    }

    public static boolean isUsingDatabaseCatalog() {
        List<Map<String, Object>> list = loadAllProducts();
        return !list.isEmpty() && Boolean.TRUE.equals(list.get(0).get("from_database"));
    }

    public static void invalidateCatalogCache() {
        catalogCacheTimestamp = 0L;
    }

    private static List<Map<String, Object>> fetchProductsFromMysql(List<Map<String, Object>> localSpecs) {
        String sql = """
                SELECT p.id, p.sku, p.name, p.description, p.price, p.image_url,
                       p.category_id, COALESCE(c.name, 'Thiết bị di động') AS category_name,
                       COALESCE(c.slug, '') AS category_slug,
                       p.brand_id, COALESCE(b.name, '') AS brand_name,
                       COALESCE(b.slug, '') AS brand_slug,
                       p.status
                FROM products p
                LEFT JOIN categories c ON p.category_id = c.id
                LEFT JOIN brands b ON p.brand_id = b.id
                WHERE p.status = 'ACTIVE'
                ORDER BY p.created_at DESC
                """;
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection conn = openConnection(config.settings.DB_CATALOG_NAME);
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                long id = rs.getLong("id");
                String sku = rs.getString("sku");
                String name = rs.getString("name");
                String description = rs.getString("description");
                BigDecimal priceDec = rs.getBigDecimal("price");
                long priceVnd = priceDec != null ? priceDec.longValue() : 0L;
                String imageUrl = rs.getString("image_url");
                String categoryName = rs.getString("category_name");
                String brandName = rs.getString("brand_name");

                out.add(buildUnifiedProductMap(
                        id, sku, name, description, priceVnd, imageUrl, categoryName, brandName, localSpecs
                ));
            }
        } catch (Exception e) {
            log.fine("Không đọc được products từ MySQL (" + config.settings.DB_CATALOG_NAME + "): " + e.getMessage());
        }
        return out;
    }

    public static String httpGet(String url, int timeoutMs) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .GET()
                    .build();
            HttpResponse<String> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return resp.statusCode() == 200 ? resp.body() : null;
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> fetchProductsFromCatalogService(List<Map<String, Object>> localSpecs) {
        List<String> candidateUrls = List.of(
                config.settings.CATALOG_SERVICE_URL + "/api/products",
                config.settings.GATEWAY_URL + "/api/products"
        );
        for (String url : candidateUrls) {
            String body = httpGet(url, 1200);
            if (body == null) continue;
            List<Map<String, Object>> items = schemas.Json.parseObjectList(body);
            List<Map<String, Object>> out = new ArrayList<>();
            for (Map<String, Object> item : items) {
                Long id = asLong(item.get("id"));
                if (id == null) continue;
                String sku = schemas.nonNullStr(item.get("sku"));
                String name = schemas.nonNullStr(item.get("name"));
                String description = schemas.nonNullStr(item.get("description"));
                Double priceD = schemas.asDouble(item.get("price"));
                long priceVnd = priceD != null ? priceD.longValue() : 0L;
                String imageUrl = schemas.nonNullStr(item.get("imageUrl"));
                String categoryName = schemas.nonNullStr(item.get("categoryName"));
                String brandName = schemas.nonNullStr(item.get("brandName"));
                out.add(buildUnifiedProductMap(
                        id, sku, name, description, priceVnd, imageUrl, categoryName, brandName, localSpecs
                ));
            }
            if (!out.isEmpty()) {
                return out;
            }
        }
        return Collections.emptyList();
    }

    private static Map<String, Object> buildUnifiedProductMap(
            long id,
            String sku,
            String name,
            String description,
            long priceVnd,
            String imageUrl,
            String categoryName,
            String brandName,
            List<Map<String, Object>> localSpecs
    ) {
        Map<String, Object> spec = findMatchingSpec(name, localSpecs);
        Map<String, Object> m = new LinkedHashMap<>();
        if (spec != null) {
            m.putAll(spec);
        }
        // Dữ liệu từ CSDL luôn là nguồn sự thật chính thức
        m.put("id", String.valueOf(id));
        m.put("product_id", id);
        m.put("sku", sku != null ? sku : "");
        m.put("name", name != null ? name : "");
        m.put("brand", (brandName != null && !brandName.isBlank()) ? brandName : schemas.nonNullStr(m.get("brand")));
        m.put("category", (categoryName != null && !categoryName.isBlank()) ? categoryName : "Điện thoại");
        m.put("price_vnd", (int) Math.min(Integer.MAX_VALUE, Math.max(0L, priceVnd)));
        m.put("image_url", imageUrl != null ? imageUrl : "");
        m.put("description", description != null ? description : "");
        m.put("from_database", true);

        if (schemas.nonNullStr(m.get("summary")).isEmpty() && description != null && !description.isBlank()) {
            m.put("summary", description);
        } else if (description != null && !description.isBlank()) {
            m.put("summary", description);
        }
        if (!(m.get("pros") instanceof List<?>)) {
            m.put("pros", List.of("Hàng chính hãng VN/A", "Bảo hành 12 tháng toàn quốc"));
        }
        if (!(m.get("cons") instanceof List<?>)) {
            m.put("cons", Collections.emptyList());
        }
        if (!(m.get("storage_gb") instanceof List<?>)) {
            m.put("storage_gb", Collections.emptyList());
        }
        return m;
    }

    private static Map<String, Object> findMatchingSpec(String productName, List<Map<String, Object>> specs) {
        if (productName == null || productName.isBlank() || specs.isEmpty()) {
            return null;
        }
        String norm = normalize(productName);
        Map<String, Object> best = null;
        int bestScore = 0;
        for (Map<String, Object> s : specs) {
            String specName = normalize(schemas.nonNullStr(s.get("name")));
            if (specName.isEmpty()) continue;
            if (norm.equals(specName)) {
                return s;
            }
            int score = 0;
            if (norm.contains(specName) || specName.contains(norm)) {
                score = Math.min(norm.length(), specName.length()) + 20;
            } else {
                String[] tokens = specName.split("\\s+");
                int matched = 0;
                for (String t : tokens) {
                    if (t.length() >= 2 && norm.contains(t)) {
                        matched++;
                    }
                }
                if (matched >= Math.max(2, tokens.length - 1)) {
                    score = matched * 10;
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = s;
            }
        }
        return bestScore >= 20 ? best : null;
    }

    public static List<Map<String, Object>> loadLocalSpecs() {
        Path path = Path.of(config.settings.PHONES_SPEC_PATH);
        if (!Files.exists(path)) {
            return Collections.emptyList();
        }
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            return schemas.Json.parseObjectList(raw);
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    public static Map<String, Object> findProductByQuery(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        String q = normalize(query);
        List<Map<String, Object>> products = loadAllProducts();
        Map<String, Object> best = null;
        int bestScore = 0;
        for (Map<String, Object> p : products) {
            String name = normalize(schemas.nonNullStr(p.get("name")));
            String sku = normalize(schemas.nonNullStr(p.get("sku")));
            if (q.equals(name) || (!sku.isEmpty() && q.equals(sku))) {
                return p;
            }
            int score = 0;
            if (!name.isEmpty() && (name.contains(q) || q.contains(name))) {
                score = 50 + Math.min(name.length(), q.length());
            } else {
                for (String w : q.split("\\s+")) {
                    if (w.length() >= 2 && name.contains(w)) {
                        score += 10;
                    }
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = p;
            }
        }
        return bestScore >= 20 ? best : null;
    }

    // =========================================================================
    // 2. TRẠNG THÁI CÒN MÁY / HẾT MÁY (MySQL electronics_inventory_db -> HTTP :8083)
    // =========================================================================
    public static Boolean isProductInStock(long productId) {
        String sql = "SELECT (quantity_on_hand - reserved_quantity) AS available FROM product_stocks WHERE product_id = ?";
        try (Connection conn = openConnection(config.settings.DB_INVENTORY_NAME);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, productId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("available") > 0;
                }
            }
        } catch (Exception e) {
            log.fine("Không đọc được trạng thái máy từ MySQL (" + config.settings.DB_INVENTORY_NAME + "): " + e.getMessage());
        }

        String body = httpGet(config.settings.INVENTORY_SERVICE_URL + "/api/stocks/" + productId, 1200);
        if (body != null) {
            Map<String, Object> parsed = schemas.Json.parseObject(body);
            Integer available = schemas.asInt(parsed.get("availableQuantity"));
            if (available != null) {
                return available > 0;
            }
            Integer onHand = schemas.asInt(parsed.get("quantityOnHand"));
            Integer reserved = schemas.asInt(parsed.get("reservedQuantity"));
            if (onHand != null) {
                return (onHand - (reserved != null ? reserved : 0)) > 0;
            }
        }
        return null;
    }

    // =========================================================================
    // 3. ORDER LOOKUP (MySQL electronics_order_db)
    // =========================================================================
    public static Map<String, Object> fetchOrderByCode(String orderCode) {
        if (orderCode == null || orderCode.isBlank()) {
            return null;
        }
        String sql = "SELECT order_code, status, payment_method, payment_status, branch_name, final_amount, created_at FROM orders WHERE order_code = ?";
        try (Connection conn = openConnection(config.settings.DB_ORDER_NAME);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, orderCode.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("found", true);
                    m.put("order_code", rs.getString("order_code"));
                    m.put("status", rs.getString("status"));
                    m.put("payment_method", rs.getString("payment_method"));
                    m.put("payment_status", rs.getString("payment_status"));
                    m.put("branch_name", rs.getString("branch_name"));
                    m.put("final_amount", rs.getBigDecimal("final_amount"));
                    m.put("source", "mysql");
                    return m;
                }
            }
        } catch (Exception e) {
            log.fine("Không đọc được order từ MySQL: " + e.getMessage());
        }
        return null;
    }

    // =========================================================================
    // 4. CHAT SESSIONS & HISTORY (TTL 5 phút trong electronics_ai_db)
    // =========================================================================
    public static void saveChatTurn(
            String sessionKey,
            String userMessage,
            String assistantReply,
            List<Map<String, Object>> sources
    ) {
        if (sessionKey == null || sessionKey.isBlank()) {
            return;
        }
        if (!ensureAiSchema()) {
            return;
        }
        int ttlMin = Math.max(1, config.settings.CHAT_TTL_MINUTES);
        try (Connection conn = openConnection(config.settings.DB_AI_NAME)) {
            long sessionId = ensureActiveSession(conn, sessionKey.trim(), ttlMin);
            String insertMsg = "INSERT INTO chat_messages (session_id, role, content, sources_json) VALUES (?, ?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(insertMsg)) {
                ps.setLong(1, sessionId);
                ps.setString(2, "user");
                ps.setString(3, userMessage != null ? userMessage : "");
                ps.setString(4, null);
                ps.executeUpdate();

                if (assistantReply != null && !assistantReply.isBlank()) {
                    ps.setLong(1, sessionId);
                    ps.setString(2, "assistant");
                    ps.setString(3, assistantReply);
                    ps.setString(4, (sources != null && !sources.isEmpty()) ? schemas.Json.stringify(sources) : null);
                    ps.executeUpdate();
                }
            }
        } catch (Exception e) {
            log.warning("Không lưu được lịch sử chat vào MySQL: " + e.getMessage());
        }
    }

    public static Map<String, Object> getChatHistory(String sessionKey) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("session_id", sessionKey);
        out.put("expired", false);
        out.put("messages", Collections.emptyList());

        if (sessionKey == null || sessionKey.isBlank() || !ensureAiSchema()) {
            return out;
        }
        try (Connection conn = openConnection(config.settings.DB_AI_NAME)) {
            String findSql = "SELECT id, status, expires_at, last_activity_at FROM chat_sessions WHERE session_key = ?";
            long sessionId = -1L;
            String status = null;
            Timestamp expiresAt = null;
            Timestamp lastActivityAt = null;

            try (PreparedStatement ps = conn.prepareStatement(findSql)) {
                ps.setString(1, sessionKey.trim());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        sessionId = rs.getLong("id");
                        status = rs.getString("status");
                        expiresAt = rs.getTimestamp("expires_at");
                        lastActivityAt = rs.getTimestamp("last_activity_at");
                    }
                }
            }

            if (sessionId < 0) {
                return out;
            }
            long now = System.currentTimeMillis();
            if (!"ACTIVE".equals(status) || (expiresAt != null && expiresAt.getTime() <= now)) {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE chat_sessions SET status = 'EXPIRED' WHERE id = ? AND status = 'ACTIVE'")) {
                    ps.setLong(1, sessionId);
                    ps.executeUpdate();
                }
                out.put("expired", true);
                return out;
            }

            List<Map<String, Object>> msgs = new ArrayList<>();
            String msgSql = "SELECT id, role, content, sources_json, created_at FROM chat_messages WHERE session_id = ? ORDER BY id ASC";
            try (PreparedStatement ps = conn.prepareStatement(msgSql)) {
                ps.setLong(1, sessionId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("id", String.valueOf(rs.getLong("id")));
                        m.put("role", rs.getString("role"));
                        m.put("content", rs.getString("content"));
                        String srcJson = rs.getString("sources_json");
                        if (srcJson != null && !srcJson.isBlank()) {
                            m.put("sources", schemas.Json.parseObjectList(srcJson));
                        }
                        msgs.add(m);
                    }
                }
            }
            out.put("messages", msgs);
            out.put("last_activity_at", lastActivityAt != null ? lastActivityAt.getTime() : now);
            out.put("expires_at", expiresAt != null ? expiresAt.getTime() : now + config.settings.CHAT_TTL_MINUTES * 60_000L);
            return out;
        } catch (Exception e) {
            log.warning("Lỗi đọc lịch sử chat từ MySQL: " + e.getMessage());
            return out;
        }
    }

    public static boolean resetChatSession(String sessionKey) {
        if (sessionKey == null || sessionKey.isBlank() || !ensureAiSchema()) {
            return false;
        }
        try (Connection conn = openConnection(config.settings.DB_AI_NAME);
             PreparedStatement ps = conn.prepareStatement("UPDATE chat_sessions SET status = 'RESET' WHERE session_key = ?")) {
            ps.setString(1, sessionKey.trim());
            ps.executeUpdate();
            return true;
        } catch (Exception e) {
            log.warning("Lỗi reset chat session: " + e.getMessage());
            return false;
        }
    }

    private static long ensureActiveSession(Connection conn, String sessionKey, int ttlMinutes) throws SQLException {
        String findSql = "SELECT id, status, expires_at FROM chat_sessions WHERE session_key = ?";
        try (PreparedStatement ps = conn.prepareStatement(findSql)) {
            ps.setString(1, sessionKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    long id = rs.getLong("id");
                    String status = rs.getString("status");
                    Timestamp expiresAt = rs.getTimestamp("expires_at");
                    boolean alive = "ACTIVE".equals(status) && expiresAt != null && expiresAt.getTime() > System.currentTimeMillis();
                    if (alive) {
                        try (PreparedStatement upd = conn.prepareStatement(
                                "UPDATE chat_sessions SET last_activity_at = NOW(), expires_at = DATE_ADD(NOW(), INTERVAL ? MINUTE) WHERE id = ?"
                        )) {
                            upd.setInt(1, ttlMinutes);
                            upd.setLong(2, id);
                            upd.executeUpdate();
                        }
                        return id;
                    }
                    // Phiên cũ đã hết hạn hoặc bị reset -> đổi key cũ để lưu vết rồi tạo phiên mới
                    try (PreparedStatement arch = conn.prepareStatement(
                            "UPDATE chat_sessions SET session_key = ?, status = ? WHERE id = ?"
                    )) {
                        arch.setString(1, sessionKey + "_closed_" + id);
                        arch.setString(2, "ACTIVE".equals(status) ? "EXPIRED" : status);
                        arch.setLong(3, id);
                        arch.executeUpdate();
                    }
                }
            }
        }

        String insertSql = "INSERT INTO chat_sessions (session_key, created_at, last_activity_at, expires_at, status) "
                + "VALUES (?, NOW(), NOW(), DATE_ADD(NOW(), INTERVAL ? MINUTE), 'ACTIVE')";
        try (PreparedStatement ps = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, sessionKey);
            ps.setInt(2, ttlMinutes);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        throw new SQLException("Không tạo được chat session");
    }

    // =========================================================================
    // 5. ADVISOR FEEDBACK (electronics_ai_db.advisor_feedback)
    // =========================================================================
    public static boolean saveAdvisorFeedback(schemas.FeedbackRequest fb) {
        if (!ensureAiSchema()) {
            return false;
        }
        String sql = "INSERT INTO advisor_feedback (product_id, verdict, answers_json, comment) VALUES (?, ?, ?, ?)";
        try (Connection conn = openConnection(config.settings.DB_AI_NAME);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, fb.product_id);
            ps.setString(2, fb.verdict);
            ps.setString(3, schemas.Json.stringify(fb.answers));
            ps.setString(4, fb.comment);
            ps.executeUpdate();
            return true;
        } catch (Exception e) {
            log.warning("Không lưu được feedback vào MySQL: " + e.getMessage());
            return false;
        }
    }

    private static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static Long asLong(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).longValue();
        try {
            return Long.parseLong(String.valueOf(o));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static class DriverShim implements Driver {
        private final Driver delegate;

        DriverShim(Driver delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean acceptsURL(String u) throws SQLException {
            return delegate.acceptsURL(u);
        }

        @Override
        public Connection connect(String u, Properties p) throws SQLException {
            return delegate.connect(u, p);
        }

        @Override
        public int getMajorVersion() {
            return delegate.getMajorVersion();
        }

        @Override
        public int getMinorVersion() {
            return delegate.getMinorVersion();
        }

        @Override
        public DriverPropertyInfo[] getPropertyInfo(String u, Properties p) throws SQLException {
            return delegate.getPropertyInfo(u, p);
        }

        @Override
        public boolean jdbcCompliant() {
            return delegate.jdbcCompliant();
        }

        @Override
        public Logger getParentLogger() throws SQLFeatureNotSupportedException {
            return delegate.getParentLogger();
        }
    }
}
