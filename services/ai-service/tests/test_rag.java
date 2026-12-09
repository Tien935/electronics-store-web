package tests;

import app.core.tools;
import app.models.schemas;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Test luồng RAG + đo độ trễ.
 *
 * Chạy unit test (không cần mạng):
 *     java tests.test_rag
 * Chạy kèm integration test (cần ai-service đang chạy ở :8085):
 *     java tests.test_rag --integration
 */
public class test_rag {

    public static final String BASE = getenvOrDefault("AI_SERVICE_URL", "http://localhost:8085");

    public static final List<String> QUESTIONS = List.of(
            "So sánh iPhone 15 Pro Max và Galaxy S24 Ultra về camera",
            "Máy nào pin trâu, sạc nhanh nhất?",
            "iPhone 15 Pro Max còn hàng ở Hà Nội không?",
            "Tôi có 10 triệu, nên mua máy nào?"
    );

    public static void test_tool_availability_status() {
        Map<String, Object> r = tools.check_availability("iPhone 15 Pro Max").join();
        String status = schemas.nonNullStr(r.get("status"));
        assertTrue(Boolean.TRUE.equals(r.get("found"))
                        && ("Còn máy".equals(status) || "Hết máy".equals(status))
                        && !r.containsKey("available_branches")
                        && !r.containsKey("quantity"),
                "Kỳ vọng chỉ trả Còn máy / Hết máy (không có tồn kho chi tiết), nhận được: " + r);

        Map<String, Object> r2 = tools.check_availability("Nokia 3310").join();
        assertTrue(Boolean.FALSE.equals(r2.get("found")) && "Hết máy".equals(r2.get("status")),
                "Kỳ vọng máy không có trong danh mục trả Hết máy, nhận được: " + r2);
    }

    public static void test_tool_price_mock() {
        Map<String, Object> r = tools.get_product_price("xiaomi 14").join();
        assertTrue(Integer.valueOf(19_990_000).equals(schemas.asInt(r.get("price_vnd"))),
                "Kỳ vọng price_vnd=19990000 cho xiaomi 14, nhận được: " + r);
    }

    public static void test_chat_welcome_payload() {
        Map<String, Object> w = app.api.v1.chat.WELCOME_PAYLOAD;
        String greeting = schemas.nonNullStr(w.get("greeting"));
        List<String> suggestions = schemas.asStringList(w.get("suggestions"));
        assertTrue(!greeting.isBlank() && !suggestions.isEmpty(),
                "Kỳ vọng WELCOME_PAYLOAD có greeting và suggestions, nhận được: " + w);
    }

    public static void test_chat_session_and_product_lookup() {
        schemas.ChatRequest req = schemas.ChatRequest.fromMap(Map.of(
                "message", "Tìm điện thoại",
                "session_id", "sess_test_123"
        ));
        assertTrue("sess_test_123".equals(req.session_id),
                "Kỳ vọng session_id=sess_test_123, nhận được: " + req.session_id);

        List<Map<String, Object>> products = app.db.database_client.loadAllProducts();
        assertTrue(!products.isEmpty(), "Kỳ vọng danh sách sản phẩm không rỗng");

        Map<String, Object> found = app.db.database_client.findProductByQuery("iPhone 16 Pro Max");
        assertTrue(found != null && schemas.nonNullStr(found.get("name")).toLowerCase().contains("iphone 16 pro max"),
                "Kỳ vọng tìm được iPhone 16 Pro Max, nhận được: " + found);
    }

    @SuppressWarnings("unchecked")
    public static void test_chat_stream_latency(String question) throws Exception {
        long t0 = System.nanoTime();
        Double firstToken = null;
        StringBuilder tokens = new StringBuilder();
        List<String> toolNames = new ArrayList<>();

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        String payload = schemas.Json.stringify(Map.of("message", question));

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(BASE + "/api/v1/chat/stream"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();

        HttpResponse<InputStream> resp = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        assertTrue(resp.statusCode() == 200, "Kỳ vọng HTTP 200, nhận được: " + resp.statusCode());

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(resp.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith("data: ")) {
                    continue;
                }
                Map<String, Object> ev = schemas.Json.parseObject(line.substring(6));
                String type = schemas.nonNullStr(ev.get("type"));
                if ("token".equals(type)) {
                    if (firstToken == null) {
                        firstToken = (System.nanoTime() - t0) / 1_000_000_000.0;
                    }
                    tokens.append(schemas.nonNullStr(ev.get("data")));
                } else if ("tool".equals(type)) {
                    Map<String, Object> data = (Map<String, Object>) ev.get("data");
                    toolNames.add(schemas.nonNullStr(data.get("name")));
                } else if ("error".equals(type)) {
                    throw new AssertionError("SSE trả về error: " + ev.get("data"));
                }
            }
        }

        double total = (System.nanoTime() - t0) / 1_000_000_000.0;
        System.out.printf(Locale.US, "\n[%s]\n  TTFT=%.2fs  total=%.2fs  tools=%s\n",
                question, firstToken != null ? firstToken : -1.0, total, toolNames);

        assertTrue(!tokens.toString().trim().isEmpty(), "Phản hồi token bị rỗng");
        assertTrue(firstToken != null && firstToken < 6.0, "TTFT vượt quá 6s: " + firstToken);
    }

    public static void main(String[] args) throws Exception {
        boolean runIntegration = Arrays.asList(args).contains("--integration");

        test_tool_availability_status();
        System.out.println("[PASS] test_tool_availability_status");

        test_tool_price_mock();
        System.out.println("[PASS] test_tool_price_mock");

        test_chat_welcome_payload();
        System.out.println("[PASS] test_chat_welcome_payload");

        test_chat_session_and_product_lookup();
        System.out.println("[PASS] test_chat_session_and_product_lookup");

        if (runIntegration) {
            for (String q : QUESTIONS) {
                test_chat_stream_latency(q);
                System.out.println("[PASS] test_chat_stream_latency: " + q);
            }
        } else {
            System.out.println("[SKIP] integration tests (chạy với --integration để test stream)");
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static String getenvOrDefault(String key, String defaultVal) {
        String val = System.getenv(key);
        return (val != null && !val.isEmpty()) ? val : defaultVal;
    }
}
