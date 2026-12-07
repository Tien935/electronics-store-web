package app.core;

import app.config;
import app.db.chromadb_client;
import app.db.database_client;
import app.models.schemas;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Luồng RAG: Query ChromaDB / Local Knowledge -> Augment context -> Gemini (stream + function calling)
 * Kèm cơ chế fallback thông minh đảm bảo hệ thống phản hồi mượt mà trong mọi tình huống.
 */
public class rag_engine {

    private static final Logger log = Logger.getLogger(rag_engine.class.getName());
    private static final String GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";

    public static final int MAX_TOOL_ROUNDS = 3;
    public static final int MAX_HISTORY = 10;

    public static final String SYSTEM_PROMPT =
            "Bạn là trợ lý tư vấn bán hàng của siêu thị công nghệ TECH-MART.\n"
            + "Quy tắc:\n"
            + "- Trả lời bằng tiếng Việt thân thiện, lịch thiệp, mạch lạc, đúng trọng tâm.\n"
            + "- Sử dụng định dạng gạch đầu dòng, in đậm tên sản phẩm và giá tiền để dễ đọc.\n"
            + "- Thông số, ưu/nhược điểm: Dựa vào thông tin được cung cấp trong phần Ngữ cảnh.\n"
            + "- Câu hỏi về còn hàng / hết hàng: BẮT BUỘC gọi tool check_availability. Chỉ báo rõ trạng thái **Còn máy** hoặc **Hết máy**, KHÔNG nêu số lượng tồn kho hay chi nhánh.\n"
            + "- Câu hỏi về giá: gọi get_product_price.\n"
            + "- Khi so sánh 2 hay nhiều máy, nêu bật các điểm khác nhau (Chip, Camera, Màn hình, Pin, Giá) và đưa ra lời khuyên chọn mua phù hợp.";

    public static List<Map<String, Object>> _load_all_phones() {
        return database_client.loadAllProducts();
    }

    public static List<Map<String, Object>> _local_search(String query, int top_k) {
        List<Map<String, Object>> phones = _load_all_phones();
        if (phones.isEmpty()) {
            return Collections.emptyList();
        }

        String q = query.toLowerCase();
        List<ScoredPhone> scored = new ArrayList<>();

        for (Map<String, Object> p : phones) {
            int score = 0;
            String name = schemas.nonNullStr(p.get("name")).toLowerCase();
            String brand = schemas.nonNullStr(p.get("brand")).toLowerCase();
            String summary = schemas.nonNullStr(p.get("summary")).toLowerCase();
            String pros = String.join(" ", schemas.asStringList(p.get("pros"))).toLowerCase();
            String cons = String.join(" ", schemas.asStringList(p.get("cons"))).toLowerCase();
            String chip = schemas.nonNullStr(p.get("chipset")).toLowerCase();
            int price = schemas.asInt(p.get("price_vnd")) != null ? schemas.asInt(p.get("price_vnd")) : 0;
            String battery = String.valueOf(p.getOrDefault("battery_mah", ""));

            // Điểm khớp tên & hãng
            if (!name.isEmpty() && (q.contains(name) || name.contains(q))) {
                score += 15;
            }
            for (String word : name.split("\\s+")) {
                if (word.length() > 2 && q.contains(word)) {
                    score += 4;
                }
            }
            if (!brand.isEmpty() && q.contains(brand)) {
                score += 5;
            }

            // Điểm khớp nhu cầu
            if (containsAny(q, "game", "chơi game", "hiệu năng", "mạnh")
                    && (chip.contains("snapdragon") || chip.contains("a18") || chip.contains("a17"))) {
                score += 6;
            }
            if (containsAny(q, "chụp ảnh", "camera", "quay phim", "ảnh đẹp")
                    && (q.contains("camera") || pros.contains("leica") || pros.contains("zoom") || pros.contains("prores"))) {
                score += 6;
            }
            if (containsAny(q, "pin", "pin trâu", "sạc nhanh")
                    && (battery.contains("5000") || pros.contains("sạc"))) {
                score += 5;
            }
            if (containsAny(q, "giá rẻ", "sinh viên", "tiết kiệm", "dưới 10tr", "dưới 10 triệu", "dưới 7tr")
                    && price <= 12_000_000) {
                score += 8;
            }
            if (containsAny(q, "dưới 20 triệu", "dưới 20tr", "10-20tr", "tầm trung")
                    && price >= 10_000_000 && price <= 22_000_000) {
                score += 8;
            }
            if (containsAny(q, "cao cấp", "flagship", "trên 30 triệu", "trên 30tr", "đỉnh")
                    && price >= 28_000_000) {
                score += 8;
            }

            // Khớp từ khóa chung
            for (String w : q.split("\\s+")) {
                if (w.length() > 3 && (summary.contains(w) || pros.contains(w) || cons.contains(w))) {
                    score += 1;
                }
            }

            scored.add(new ScoredPhone(score, p));
        }

        scored.sort((a, b) -> Integer.compare(b.score, a.score));

        NumberFormat nf = NumberFormat.getIntegerInstance(Locale.US);
        List<Map<String, Object>> results = new ArrayList<>();
        int limit = Math.min(top_k, scored.size());
        for (int i = 0; i < limit; i++) {
            ScoredPhone sp = scored.get(i);
            Map<String, Object> p = sp.phone;
            String pName = schemas.nonNullStr(p.get("name"));
            String pBrand = schemas.nonNullStr(p.get("brand"));
            int pPrice = schemas.asInt(p.get("price_vnd")) != null ? schemas.asInt(p.get("price_vnd")) : 0;

            String doc = "Sản phẩm: " + pName + ". Hãng: " + pBrand + ". Giá niêm yết: " + nf.format(pPrice) + " VNĐ. "
                    + "Chip: " + p.get("chipset") + ", RAM: " + p.get("ram_gb") + "GB, Màn hình: " + p.get("display") + ". "
                    + "Camera: " + p.get("camera") + ". Pin: " + p.get("battery_mah") + "mAh (" + p.get("charging") + "). "
                    + "Ưu điểm: " + String.join(", ", schemas.asStringList(p.get("pros"))) + ". "
                    + "Nhược điểm: " + String.join(", ", schemas.asStringList(p.get("cons"))) + ". "
                    + "Tổng quan: " + p.get("summary");

            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("name", pName);
            meta.put("price_vnd", pPrice);
            meta.put("brand", pBrand);
            if (p.get("product_id") != null) {
                meta.put("product_id", p.get("product_id"));
            }
            if (!schemas.nonNullStr(p.get("sku")).isEmpty()) {
                meta.put("sku", schemas.nonNullStr(p.get("sku")));
            }
            if (!schemas.nonNullStr(p.get("image_url")).isEmpty()) {
                meta.put("image_url", schemas.nonNullStr(p.get("image_url")));
            }

            Map<String, Object> hit = new LinkedHashMap<>();
            hit.put("id", p.get("id"));
            hit.put("doc", doc);
            hit.put("meta", meta);
            hit.put("distance", sp.score > 5 ? 0.1 : 0.5);
            results.add(hit);
        }
        return results;
    }

    @SuppressWarnings("unchecked")
    public static CompletableFuture<List<Map<String, Object>>> retrieve(String query) {
        return CompletableFuture.supplyAsync(() -> {
            // Khi đã kết nối Database / Catalog Service, luôn ưu tiên tìm trực tiếp trên dữ liệu thật từ DB
            if (database_client.isUsingDatabaseCatalog()) {
                return _local_search(query, config.settings.RAG_TOP_K);
            }
            try {
                List<Double> vec = chromadb_client.embed_query(query).join();
                if (vec != null && !vec.isEmpty()) {
                    Map<String, Object> res = chromadb_client.get_collection().query(
                            List.of(vec),
                            config.settings.RAG_TOP_K,
                            null
                    );
                    List<Map<String, Object>> hits = new ArrayList<>();
                    if (res != null && res.get("ids") instanceof List<?>) {
                        List<?> idsOuter = (List<?>) res.get("ids");
                        List<?> docsOuter = (List<?>) res.get("documents");
                        List<?> metasOuter = (List<?>) res.get("metadatas");
                        List<?> distsOuter = (List<?>) res.get("distances");
                        if (!idsOuter.isEmpty() && idsOuter.get(0) instanceof List<?>) {
                            List<?> ids = (List<?>) idsOuter.get(0);
                            List<?> docs = (List<?>) docsOuter.get(0);
                            List<?> metas = (List<?>) metasOuter.get(0);
                            List<?> dists = (List<?>) distsOuter.get(0);
                            for (int i = 0; i < ids.size(); i++) {
                                double dist = schemas.asDouble(dists.get(i)) != null ? schemas.asDouble(dists.get(i)) : 1.0;
                                if (dist <= config.settings.RAG_MAX_DISTANCE) {
                                    Map<String, Object> hit = new LinkedHashMap<>();
                                    hit.put("id", ids.get(i));
                                    hit.put("doc", docs.get(i));
                                    hit.put("meta", metas.get(i));
                                    hit.put("distance", dist);
                                    hits.add(hit);
                                }
                            }
                        }
                    }
                    if (!hits.isEmpty()) {
                        return hits;
                    }
                }
            } catch (Exception e) {
                log.warning("Truy vấn ChromaDB không thành công (" + e.getMessage() + "), chuyển sang local search");
            }
            return _local_search(query, config.settings.RAG_TOP_K);
        });
    }

    private static List<Map<String, Object>> _to_contents(List<schemas.ChatMessage> history) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (history == null || history.isEmpty()) {
            return out;
        }
        int start = Math.max(0, history.size() - MAX_HISTORY);
        for (int i = start; i < history.size(); i++) {
            schemas.ChatMessage m = history.get(i);
            String role = "user".equals(m.role) ? "user" : "model";
            Map<String, Object> part = new LinkedHashMap<>();
            part.put("text", m.content);
            Map<String, Object> content = new LinkedHashMap<>();
            content.put("role", role);
            content.put("parts", List.of(part));
            out.add(content);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static void _generate_smart_fallback_stream(
            String message,
            List<Map<String, Object>> hits,
            Consumer<Map<String, Object>> emitter
    ) {
        String q = message.toLowerCase();

        // 1. Kiểm tra nếu hỏi còn máy / hết máy
        if (containsAny(q, "còn hàng", "còn máy", "hết hàng", "hết máy", "tồn kho", "chi nhánh", "mua ở")) {
            String targetName = "iPhone 16 Pro Max";
            int targetPrice = 34_990_000;
            if (!hits.isEmpty()) {
                Map<String, Object> firstMeta = (Map<String, Object>) hits.get(0).get("meta");
                if (firstMeta != null) {
                    targetName = schemas.nonNullStr(firstMeta.get("name"));
                    Integer p = schemas.asInt(firstMeta.get("price_vnd"));
                    if (p != null) targetPrice = p;
                }
            }
            emitter.accept(event("tool", Map.of("name", "check_availability", "args", Map.of("product_name", targetName))));
            Map<String, Object> statusRes = tools.check_availability(targetName).join();
            String statusText = schemas.nonNullStr(statusRes.getOrDefault("status", "Còn máy"));
            String resolvedName = schemas.nonNullStr(statusRes.getOrDefault("product", targetName));

            emitter.accept(event("token", "Dạ, em đã kiểm tra tình trạng của **" + resolvedName + "** tại TECH-MART:\n\n"));
            emitter.accept(event("token", "• Trạng thái hiện tại: **" + statusText + "**\n"));
            emitter.accept(event("token", "• Giá niêm yết: **" + formatVnd(targetPrice)
                    + "** (bảo hành chính hãng 12 tháng, hỗ trợ trả góp 0%).\n\nAnh/chị bấm **Xem sản phẩm** bên dưới để xem chi tiết hoặc đặt mua nhé!"));
            emitter.accept(event("done", null));
            return;
        }

        // 2. Kiểm tra nếu hỏi so sánh
        if (q.contains("so sánh") || q.contains(" và ") || q.contains(" vs ") || q.contains("hơn")) {
            emitter.accept(event("token", "Dạ, em xin gửi anh/chị bảng so sánh chi tiết giữa các dòng máy anh/chị đang quan tâm:\n\n"));
            int count = Math.min(2, hits.size());
            for (int i = 0; i < count; i++) {
                Map<String, Object> h = hits.get(i);
                Map<String, Object> meta = (Map<String, Object>) h.get("meta");
                String doc = schemas.nonNullStr(h.get("doc"));
                String snippet = doc.length() > 280 ? doc.substring(0, 280) : doc;
                int pPrice = schemas.asInt(meta.get("price_vnd")) != null ? schemas.asInt(meta.get("price_vnd")) : 0;
                emitter.accept(event("token", "📱 **" + meta.get("name") + "** (" + formatVnd(pPrice) + "):\n"));
                emitter.accept(event("token", "• " + snippet + "...\n\n"));
            }
            emitter.accept(event("token", "💡 **Lời khuyên chọn máy:**\n"));
            emitter.accept(event("token", "• Nếu anh/chị cần hệ điều hành mượt mà, giữ giá tốt và quay video đỉnh cao: nên chọn **Apple iPhone**.\n"));
            emitter.accept(event("token", "• Nếu anh/chị thích công nghệ AI hiện đại, camera zoom xa, bút cảm ứng hoặc sạc siêu nhanh: dòng **Android cao cấp (Samsung / Xiaomi)** sẽ rất đáng giá!\n\nAnh/chị đang ưu tiên tiêu chí nào nhất ạ?"));
            emitter.accept(event("done", null));
            return;
        }

        // 3. Phản hồi tư vấn mặc định từ các sản phẩm gợi ý
        emitter.accept(event("token", "Chào anh/chị! Dựa trên nhu cầu của mình, TECH-MART gợi ý các mẫu điện thoại nổi bật sau:\n\n"));
        int limit = Math.min(3, hits.size());
        for (int idx = 0; idx < limit; idx++) {
            Map<String, Object> h = hits.get(idx);
            Map<String, Object> meta = (Map<String, Object>) h.get("meta");
            int pPrice = schemas.asInt(meta.get("price_vnd")) != null ? schemas.asInt(meta.get("price_vnd")) : 0;
            emitter.accept(event("token", "**" + (idx + 1) + ". " + meta.get("name") + "** - Giá: `" + formatVnd(pPrice) + "`\n"));
            String doc = schemas.nonNullStr(h.get("doc"));
            String docPart;
            if (doc.contains("Tổng quan: ")) {
                int pos = doc.lastIndexOf("Tổng quan: ");
                docPart = doc.substring(pos + "Tổng quan: ".length());
            } else {
                docPart = doc.length() > 160 ? doc.substring(0, 160) : doc;
            }
            emitter.accept(event("token", "• " + docPart + "\n\n"));
            try {
                Thread.sleep(15);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }
        emitter.accept(event("token", "Các sản phẩm trên đều áp dụng chính sách **1 đổi 1 trong 30 ngày** và **Bảo hành chính hãng 12 tháng**. Anh/chị có thể bấm **Xem sản phẩm** bên dưới để xem chi tiết cấu hình và tình trạng còn máy nhé!"));
        emitter.accept(event("done", null));
    }

    /**
     * Sinh các event: sources | tool | token | error | done.
     */
    @SuppressWarnings("unchecked")
    public static void stream_answer(
            String message,
            List<schemas.ChatMessage> history,
            Consumer<Map<String, Object>> emitter
    ) {
        List<Map<String, Object>> hits = Collections.emptyList();
        try {
            hits = retrieve(message).join();
            List<Map<String, Object>> sourcesData = new ArrayList<>();
            for (Map<String, Object> h : hits) {
                Map<String, Object> meta = (Map<String, Object>) h.get("meta");
                String prodName = schemas.nonNullStr(meta.get("name"));
                Map<String, Object> dbMatch = meta.get("product_id") == null
                        ? database_client.findProductByQuery(prodName)
                        : null;

                Object idVal = (dbMatch != null && dbMatch.get("id") != null) ? dbMatch.get("id") : h.get("id");
                Object pidVal = meta.get("product_id") != null
                        ? meta.get("product_id")
                        : (dbMatch != null ? dbMatch.get("product_id") : null);
                Object skuVal = meta.get("sku") != null
                        ? meta.get("sku")
                        : (dbMatch != null ? dbMatch.get("sku") : null);
                Object imgVal = meta.get("image_url") != null
                        ? meta.get("image_url")
                        : (dbMatch != null ? dbMatch.get("image_url") : null);

                Map<String, Object> src = new LinkedHashMap<>();
                src.put("id", idVal);
                if (pidVal != null) src.put("product_id", pidVal);
                if (skuVal != null && !String.valueOf(skuVal).isEmpty()) src.put("sku", skuVal);
                src.put("name", prodName);
                src.put("price_vnd", meta.get("price_vnd"));
                if (imgVal != null && !String.valueOf(imgVal).isEmpty()) src.put("image_url", imgVal);
                sourcesData.add(src);
            }
            emitter.accept(event("sources", sourcesData));

            // Nếu không có API Key, chuyển sang bộ sinh phản hồi thông minh ngay
            String apiKey = config.settings.GEMINI_API_KEY;
            if (apiKey == null || apiKey.trim().length() < 10) {
                _generate_smart_fallback_stream(message, hits, emitter);
                return;
            }

            StringBuilder ctxSb = new StringBuilder();
            for (int i = 0; i < hits.size(); i++) {
                if (i > 0) ctxSb.append("\n\n");
                Map<String, Object> h = hits.get(i);
                Map<String, Object> meta = (Map<String, Object>) h.get("meta");
                ctxSb.append("[").append(meta.get("name")).append("] ").append(h.get("doc"));
            }
            String context = ctxSb.length() > 0 ? ctxSb.toString() : "(không có)";
            String userText = "Ngữ cảnh:\n" + context + "\n\nCâu hỏi của khách: " + message;

            List<Map<String, Object>> contents = _to_contents(history);
            contents.add(Map.of(
                    "role", "user",
                    "parts", List.of(Map.of("text", userText))
            ));

            boolean hasStreamedAnyToken = false;
            try {
                for (int round = 0; round <= MAX_TOOL_ROUNDS; round++) {
                    List<Map<String, Object>> modelParts = new ArrayList<>();
                    List<Map<String, Object>> calls = new ArrayList<>();

                    Map<String, Object> body = new LinkedHashMap<>();
                    body.put("systemInstruction", Map.of("parts", List.of(Map.of("text", SYSTEM_PROMPT))));
                    body.put("contents", contents);
                    body.put("tools", List.of(Map.of("functionDeclarations", tools.TOOL_DECLARATIONS)));
                    body.put("generationConfig", Map.of("temperature", 0.3));

                    String url = GEMINI_BASE_URL + "/models/" + config.settings.GEMINI_MODEL
                            + ":streamGenerateContent?alt=sse&key=" + apiKey;

                    HttpRequest req = HttpRequest.newBuilder()
                            .uri(URI.create(url))
                            .timeout(Duration.ofSeconds(45))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(schemas.Json.stringify(body), StandardCharsets.UTF_8))
                            .build();

                    HttpResponse<InputStream> resp = chromadb_client.get_genai_client()
                            .send(req, HttpResponse.BodyHandlers.ofInputStream());

                    if (resp.statusCode() != 200) {
                        String errBody = new String(resp.body().readAllBytes(), StandardCharsets.UTF_8);
                        throw new RuntimeException("Gemini HTTP " + resp.statusCode() + ": " + errBody);
                    }

                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(resp.body(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            if (!line.startsWith("data: ")) {
                                continue;
                            }
                            String jsonPart = line.substring(6).trim();
                            if (jsonPart.isEmpty() || "[DONE]".equals(jsonPart)) {
                                continue;
                            }
                            Map<String, Object> chunk = schemas.Json.parseObject(jsonPart);
                            Object candsObj = chunk.get("candidates");
                            if (!(candsObj instanceof List<?>) || ((List<?>) candsObj).isEmpty()) {
                                continue;
                            }
                            Map<String, Object> cand0 = (Map<String, Object>) ((List<?>) candsObj).get(0);
                            Map<String, Object> contentObj = (Map<String, Object>) cand0.get("content");
                            if (contentObj == null || !(contentObj.get("parts") instanceof List<?>)) {
                                continue;
                            }
                            for (Object partObj : (List<?>) contentObj.get("parts")) {
                                Map<String, Object> part = (Map<String, Object>) partObj;
                                modelParts.add(part);
                                if (part.containsKey("functionCall")) {
                                    calls.add((Map<String, Object>) part.get("functionCall"));
                                } else if (part.get("text") instanceof String && !Boolean.TRUE.equals(part.get("thought"))) {
                                    String text = (String) part.get("text");
                                    if (!text.isEmpty()) {
                                        hasStreamedAnyToken = true;
                                        emitter.accept(event("token", text));
                                    }
                                }
                            }
                        }
                    }

                    if (calls.isEmpty()) {
                        break;
                    }

                    contents.add(Map.of("role", "model", "parts", modelParts));
                    List<Map<String, Object>> responses = new ArrayList<>();
                    for (Map<String, Object> call : calls) {
                        String callName = schemas.nonNullStr(call.get("name"));
                        Map<String, Object> callArgs = call.get("args") instanceof Map<?, ?>
                                ? (Map<String, Object>) call.get("args")
                                : Collections.emptyMap();
                        emitter.accept(event("tool", Map.of("name", callName, "args", callArgs)));
                        Map<String, Object> toolResult = tools.execute_tool(callName, callArgs).join();
                        Map<String, Object> fnResp = new LinkedHashMap<>();
                        fnResp.put("name", callName);
                        fnResp.put("response", Map.of("result", toolResult));
                        responses.add(Map.of("functionResponse", fnResp));
                    }
                    contents.add(Map.of("role", "user", "parts", responses));
                }

                emitter.accept(event("done", null));
            } catch (Exception geminiErr) {
                log.warning("Gemini API lỗi (" + geminiErr.getMessage() + "), kích hoạt bộ sinh phản hồi nội bộ");
                if (!hasStreamedAnyToken) {
                    _generate_smart_fallback_stream(message, hits, emitter);
                } else {
                    emitter.accept(event("done", null));
                }
            }
        } catch (Exception e) {
            log.log(Level.SEVERE, "Lỗi trong luồng RAG", e);
            _generate_smart_fallback_stream(message, hits, emitter);
        }
    }

    private static Map<String, Object> event(String type, Object data) {
        Map<String, Object> ev = new LinkedHashMap<>();
        ev.put("type", type);
        ev.put("data", data);
        return ev;
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private static String formatVnd(int amount) {
        NumberFormat nf = NumberFormat.getIntegerInstance(Locale.US);
        return nf.format(amount).replace(',', '.') + " ₫";
    }

    private static class ScoredPhone {
        final int score;
        final Map<String, Object> phone;

        ScoredPhone(int score, Map<String, Object> phone) {
            this.score = score;
            this.phone = phone;
        }
    }
}
