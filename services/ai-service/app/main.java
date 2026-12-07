package app;

import app.api.v1.advisor;
import app.api.v1.chat;
import app.core.tools;
import app.db.chromadb_client;
import app.db.database_client;
import app.db.seed_data;
import app.models.schemas;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * TECH-MART AI Service - Trợ lý tư vấn & Chatbot RAG (Java HTTP Server, cổng 8085).
 */
public class main {

    private static final Logger log = Logger.getLogger("ai-service");
    private static final Pattern ORIGIN_REGEX = Pattern.compile("^https?://(localhost|127\\.0\\.0\\.1|0\\.0\\.0\\.0)(:\\d+)?$");

    public static void main(String[] args) throws IOException {
        if (database_client.ensureAiSchema()) {
            log.info("Kết nối MySQL thành công (catalog/inventory/ai)");
        } else {
            log.warning("MySQL chưa sẵn sàng; AI Service chạy với catalog-service/fallback nội bộ");
        }

        // Tự động nạp dữ liệu tri thức vào ChromaDB lần đầu
        try {
            chromadb_client.ChromaCollection col = chromadb_client.get_collection();
            if (col.count() == 0) {
                int n = seed_data.seed(false);
                log.info("Khởi tạo seed dữ liệu ChromaDB thành công: " + n + " sản phẩm");
            } else {
                log.info("ChromaDB đã sẵn sàng với " + col.count() + " sản phẩm");
            }
        } catch (Exception e) {
            log.warning("ChromaDB khởi động với cấu hình dự phòng nội bộ: " + e.getMessage());
        }

        int port = config.settings.PORT;
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.setExecutor(Executors.newCachedThreadPool());

        server.createContext("/", main::handleRequest);
        server.start();
        log.info("TECH-MART AI Service (Java) đang chạy tại http://localhost:" + port);
    }

    private static void handleRequest(HttpExchange exchange) throws IOException {
        applyCorsHeaders(exchange);

        String method = exchange.getRequestMethod().toUpperCase();
        if ("OPTIONS".equals(method)) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }

        String path = normalizePath(exchange.getRequestURI().getPath());

        try {
            // 1. Khớp đường dẫn tiêu chuẩn (/api/v1), Gateway (/api/ai) và trực tiếp (/)
            if ("GET".equals(method) && matchesAny(path, "/api/v1/chat/welcome", "/api/ai/chat/welcome", "/chat/welcome")) {
                chat.chat_welcome(exchange);
                return;
            }
            if ("GET".equals(method) && matchesAny(path, "/api/v1/chat/history", "/api/ai/chat/history", "/chat/history")) {
                chat.chat_history(exchange);
                return;
            }
            if ("POST".equals(method) && matchesAny(path, "/api/v1/chat/reset", "/api/ai/chat/reset", "/chat/reset")) {
                chat.chat_reset(exchange);
                return;
            }
            if ("POST".equals(method) && matchesAny(path, "/api/v1/chat/stream", "/api/ai/chat/stream", "/chat/stream")) {
                chat.chat_stream(exchange);
                return;
            }
            if ("POST".equals(method) && matchesAny(path, "/api/v1/chat", "/api/ai/chat", "/chat")) {
                chat.handle_chat(exchange);
                return;
            }
            if ("GET".equals(method) && matchesAny(path, "/api/v1/advisor/questions", "/api/ai/advisor/questions", "/advisor/questions")) {
                advisor.get_questions(exchange);
                return;
            }
            if ("POST".equals(method) && matchesAny(path, "/api/v1/advisor/recommend", "/api/ai/advisor/recommend", "/advisor/recommend")) {
                advisor.recommend(exchange);
                return;
            }
            if ("POST".equals(method) && matchesAny(path, "/api/v1/advisor/feedback", "/api/ai/advisor/feedback", "/advisor/feedback")) {
                advisor.feedback(exchange);
                return;
            }

            // 2. Chẩn đoán cổng & Health check
            if ("GET".equals(method) && matchesAny(path, "/ports", "/api/v1/ports", "/api/ai/ports")) {
                get_ports_status(exchange);
                return;
            }
            if ("GET".equals(method) && "/health".equals(path)) {
                health(exchange);
                return;
            }
            if ("GET".equals(method) && "/".equals(path)) {
                root(exchange);
                return;
            }

            sendJson(exchange, 404, Map.of("detail", "Not Found: " + path));
        } catch (Exception e) {
            log.warning("Lỗi xử lý request " + method + " " + path + ": " + e.getMessage());
            sendJson(exchange, 500, Map.of("detail", e.getMessage() != null ? e.getMessage() : "Internal Server Error"));
        }
    }

    public static void get_ports_status(HttpExchange exchange) throws IOException {
        Map<String, Object> status = tools.check_all_ports_status().join();
        sendJson(exchange, 200, status);
    }

    public static void health(HttpExchange exchange) throws IOException {
        Map<String, Object> portsConnected = new LinkedHashMap<>();
        portsConnected.put("gateway", config.settings.GATEWAY_URL);
        portsConnected.put("identity", config.settings.IDENTITY_SERVICE_URL);
        portsConnected.put("catalog", config.settings.CATALOG_SERVICE_URL);
        portsConnected.put("inventory", config.settings.INVENTORY_SERVICE_URL);
        portsConnected.put("order", config.settings.ORDER_SERVICE_URL);
        portsConnected.put("discovery", config.settings.DISCOVERY_SERVER_URL);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "ok");
        body.put("service", "ai-service");
        body.put("port", config.settings.PORT);
        body.put("database_connected", database_client.isDatabaseReachable());
        body.put("mode", "standalone_resilient");
        body.put("ports_connected", portsConnected);
        sendJson(exchange, 200, body);
    }

    public static void root(HttpExchange exchange) throws IOException {
        Map<String, Object> endpoints = new LinkedHashMap<>();
        endpoints.put("health", "/health");
        endpoints.put("ports_diagnostic", "/ports");
        endpoints.put("chat_welcome", List.of("/api/v1/chat/welcome", "/api/ai/chat/welcome"));
        endpoints.put("chat_stream", List.of("/api/v1/chat/stream", "/api/ai/chat/stream"));
        endpoints.put("advisor_questions", List.of("/api/v1/advisor/questions", "/api/ai/advisor/questions"));
        endpoints.put("advisor_recommend", List.of("/api/v1/advisor/recommend", "/api/ai/advisor/recommend"));
        endpoints.put("advisor_feedback", List.of("/api/v1/advisor/feedback", "/api/ai/advisor/feedback"));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", "Chào mừng đến với TECH-MART AI Service API");
        body.put("port", config.settings.PORT);
        body.put("endpoints", endpoints);
        sendJson(exchange, 200, body);
    }

    private static void applyCorsHeaders(HttpExchange exchange) {
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        Headers respHeaders = exchange.getResponseHeaders();
        if (origin != null && isAllowedOrigin(origin)) {
            respHeaders.set("Access-Control-Allow-Origin", origin);
            respHeaders.set("Vary", "Origin");
        } else {
            respHeaders.set("Access-Control-Allow-Origin", "*");
        }
        respHeaders.set("Access-Control-Allow-Credentials", "true");
        respHeaders.set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        respHeaders.set("Access-Control-Allow-Headers", "*");
    }

    private static boolean isAllowedOrigin(String origin) {
        if (ORIGIN_REGEX.matcher(origin).matches()) {
            return true;
        }
        return config.settings.cors_origin_list().contains(origin);
    }

    private static String normalizePath(String path) {
        if (path == null || path.isEmpty()) return "/";
        if (path.length() > 1 && path.endsWith("/")) {
            return path.substring(0, path.length() - 1);
        }
        return path;
    }

    private static boolean matchesAny(String path, String... targets) {
        for (String t : targets) {
            if (t.equals(path)) return true;
        }
        return false;
    }

    private static void sendJson(HttpExchange exchange, int status, Object payload) throws IOException {
        byte[] bytes = schemas.Json.stringify(payload).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
