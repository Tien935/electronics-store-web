package app.api.v1;

import app.models.schemas;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * API router cho luồng tư vấn 4 bước (/advisor/questions, /advisor/recommend, /advisor/feedback).
 */
public class advisor {

    /**
     * GET /advisor/questions — Danh sách câu hỏi + lựa chọn để frontend dựng wizard.
     */
    public static void get_questions(HttpExchange exchange) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("questions", app.core.advisor.QUESTIONS);
        sendJson(exchange, 200, body);
    }

    /**
     * POST /advisor/recommend — Nhận 4 đáp án và trả về top 3 máy gợi ý.
     */
    public static void recommend(HttpExchange exchange) throws IOException {
        try {
            String rawBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Map<String, Object> map = schemas.Json.parseObject(rawBody);
            schemas.AdvisorRequest req = schemas.AdvisorRequest.fromMap(map);
            schemas.AdvisorResponse resp = app.core.advisor.recommend(req.answers).join();
            sendJson(exchange, 200, resp.toMap());
        } catch (app.core.advisor.AnswerError | schemas.ValidationException e) {
            sendJson(exchange, 422, Map.of("detail", e.getMessage()));
        } catch (Exception e) {
            Throwable cause = e.getCause();
            if (cause instanceof app.core.advisor.AnswerError) {
                sendJson(exchange, 422, Map.of("detail", cause.getMessage()));
            } else {
                sendJson(exchange, 500, Map.of("detail", e.getMessage() != null ? e.getMessage() : "Internal Server Error"));
            }
        }
    }

    /**
     * POST /advisor/feedback — Lưu phản hồi của khách hàng (HTTP 204).
     */
    public static void feedback(HttpExchange exchange) throws IOException {
        try {
            String rawBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Map<String, Object> map = schemas.Json.parseObject(rawBody);
            schemas.FeedbackRequest req = schemas.FeedbackRequest.fromMap(map);
            app.core.advisor.save_feedback(req).join();
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        } catch (schemas.ValidationException e) {
            sendJson(exchange, 422, Map.of("detail", e.getMessage()));
        }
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
