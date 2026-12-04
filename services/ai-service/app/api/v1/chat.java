package app.api.v1;

import app.core.rag_engine;
import app.models.schemas;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API router cho Chatbot RAG (/chat/welcome, /chat/stream SSE và /chat JSON).
 */
public class chat {

    public static final Map<String, Object> WELCOME_PAYLOAD = buildWelcomePayload();

    private static Map<String, Object> buildWelcomePayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", "Trợ lý AI TECH-MART");
        payload.put("greeting",
                "Xin chào anh/chị! Em là trợ lý AI tư vấn bán hàng của **TECH-MART**.\n\n"
                + "Em có thể hỗ trợ anh/chị:\n"
                + "• Tư vấn chọn điện thoại theo ngân sách và nhu cầu (chơi game, chụp ảnh, pin trâu...)\n"
                + "• So sánh chi tiết cấu hình, camera, hiệu năng và giá bán giữa các dòng máy\n"
                + "• Kiểm tra giá niêm yết và tồn kho tại **150 chi nhánh** trên toàn quốc\n\n"
                + "Anh/chị đang quan tâm mẫu điện thoại nào hoặc muốn tìm máy trong tầm giá bao nhiêu ạ?");
        payload.put("suggestions", List.of(
                "Tư vấn điện thoại tầm 10 - 20 triệu",
                "So sánh iPhone 16 Pro Max và Samsung Galaxy S24 Ultra",
                "Máy nào chụp ảnh đẹp, pin trâu?",
                "iPhone 15 Pro Max còn hàng ở Hà Nội không?"
        ));
        return Collections.unmodifiableMap(payload);
    }

    /**
     * GET /chat/welcome — Lời chào, giới thiệu và gợi ý câu hỏi nhanh khi mở khung chat trực tiếp.
     */
    public static void chat_welcome(HttpExchange exchange) throws IOException {
        sendJson(exchange, 200, WELCOME_PAYLOAD);
    }

    public static String _sse(Map<String, Object> event) {
        return "data: " + schemas.Json.stringify(event) + "\n\n";
    }

    /**
     * POST /chat/stream — SSE: mỗi dòng `data: {"type": "...", "data": ...}`.
     */
    public static void chat_stream(HttpExchange exchange) throws IOException {
        schemas.ChatRequest req;
        try {
            String rawBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            req = schemas.ChatRequest.fromMap(schemas.Json.parseObject(rawBody));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 422, Map.of("detail", e.getMessage()));
            return;
        }

        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.getResponseHeaders().set("X-Accel-Buffering", "no"); // tắt buffer nếu có Nginx phía trước
        exchange.sendResponseHeaders(200, 0);

        try (OutputStream os = exchange.getResponseBody()) {
            rag_engine.stream_answer(req.message, req.history, event -> {
                try {
                    byte[] chunk = _sse(event).getBytes(StandardCharsets.UTF_8);
                    os.write(chunk);
                    os.flush();
                } catch (IOException ignored) {
                }
            });
        }
    }

    /**
     * POST /chat — Bản không streaming, dùng cho test / tích hợp đơn giản.
     */
    @SuppressWarnings("unchecked")
    public static void handle_chat(HttpExchange exchange) throws IOException {
        schemas.ChatRequest req;
        try {
            String rawBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            req = schemas.ChatRequest.fromMap(schemas.Json.parseObject(rawBody));
        } catch (IllegalArgumentException e) {
            sendJson(exchange, 422, Map.of("detail", e.getMessage()));
            return;
        }

        StringBuilder answer = new StringBuilder();
        List<schemas.Source> sources = new ArrayList<>();

        rag_engine.stream_answer(req.message, req.history, event -> {
            String type = schemas.nonNullStr(event.get("type"));
            Object data = event.get("data");
            if ("token".equals(type) && data != null) {
                answer.append(data);
            } else if ("sources".equals(type) && data instanceof List<?>) {
                for (Object item : (List<?>) data) {
                    if (item instanceof Map<?, ?>) {
                        sources.add(schemas.Source.fromMap((Map<String, Object>) item));
                    }
                }
            } else if ("error".equals(type) && data != null) {
                answer.append(data);
            }
        });

        schemas.ChatResponse resp = new schemas.ChatResponse(answer.toString(), sources);
        sendJson(exchange, 200, resp.toMap());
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
