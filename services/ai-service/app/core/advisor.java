package app.core;

import app.config;
import app.db.chromadb_client;
import app.db.database_client;
import app.models.schemas;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

/**
 * Tư vấn theo lựa chọn: khách trả lời 4 câu -> lọc sản phẩm -> Gemini chọn top 3 -> JSON.
 * Kèm cơ chế dự phòng thông minh khi Gemini API hoặc ChromaDB không khả dụng.
 */
public class advisor {

    private static final Logger log = Logger.getLogger(advisor.class.getName());
    private static final String GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";

    public static final Path FEEDBACK_PATH = config.BASE_DIR.resolve("data").resolve("feedback.jsonl");
    public static final double PRICE_TOLERANCE = 0.15; // nới ±15% quanh khoảng giá khách chọn
    public static final int TOP_K = 6;

    // Nguồn sự thật duy nhất cho các câu hỏi: frontend lấy qua GET /advisor/questions.
    public static final List<Map<String, Object>> QUESTIONS = buildQuestions();

    public static final String ADVISOR_PROMPT =
            "Bạn là chuyên viên tư vấn điện thoại của chuỗi cửa hàng TECH-MART.\n"
            + "Dựa DUY NHẤT vào danh sách máy ứng viên, chọn tối đa 3 máy hợp nhất với nhu cầu khách, xếp theo mức phù hợp giảm dần.\n"
            + "- id phải lấy đúng từ danh sách ứng viên.\n"
            + "- reason: 1-2 câu tiếng Việt, nói rõ vì sao máy hợp với nhu cầu CỤ THỂ của khách.\n"
            + "- match_points: 2-3 ý ngắn, chỉ dùng thông số có trong danh sách, không bịa.\n"
            + "- caution: 1 điểm cần cân nhắc lấy từ nhược điểm trong danh sách; chuỗi rỗng nếu không có.\n"
            + "- summary: 1 câu tổng kết gợi ý.\n"
            + "- Nếu không máy nào khớp hoàn toàn (vd khách muốn iPhone nhưng chỉ có Android trong tầm giá), VẪN phải chọn máy gần nhất\n"
            + "  và nói rõ điểm chưa khớp trong reason. Không được trả danh sách rỗng.\n"
            + "- Viết như đang tư vấn trực tiếp cho khách; không nhắc tới \"danh sách ứng viên\", \"dữ liệu\" hay \"hệ thống\".";

    private static List<Map<String, Object>> buildQuestions() {
        List<Map<String, Object>> qs = new ArrayList<>();

        qs.add(question("budget", "Ngân sách", "Ngân sách của bạn khoảng bao nhiêu?", List.of(
                budgetOpt("under_10", "Dưới 10 triệu", 0, 10_000_000),
                budgetOpt("10_20", "10 – 20 triệu", 10_000_000, 20_000_000),
                budgetOpt("20_30", "20 – 30 triệu", 20_000_000, 30_000_000),
                budgetOpt("over_30", "Trên 30 triệu", 30_000_000, null)
        )));

        qs.add(question("usage", "Nhu cầu chính", "Bạn dùng điện thoại chủ yếu để làm gì?", List.of(
                opt("gaming", "Chơi game"),
                opt("camera", "Chụp ảnh, quay video"),
                opt("work", "Làm việc, học tập"),
                opt("basic", "Dùng cơ bản (nhắn tin, mạng xã hội)")
        )));

        qs.add(question("brand", "Hệ điều hành", "Bạn thích hệ điều hành nào?", List.of(
                opt("apple", "iPhone (iOS)"),
                opt("android", "Android"),
                opt("any", "Không quan trọng")
        )));

        qs.add(question("priority", "Ưu tiên", "Bạn ưu tiên điều gì nhất?", List.of(
                opt("battery", "Pin trâu, sạc nhanh"),
                opt("display", "Màn hình đẹp"),
                opt("performance", "Hiệu năng mạnh"),
                opt("price", "Giá tốt nhất")
        )));

        return Collections.unmodifiableList(qs);
    }

    private static Map<String, Object> question(String id, String shortName, String title, List<Map<String, Object>> options) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("short", shortName);
        m.put("title", title);
        m.put("options", options);
        return m;
    }

    private static Map<String, Object> opt(String value, String label) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("value", value);
        m.put("label", label);
        return m;
    }

    private static Map<String, Object> budgetOpt(String value, String label, Integer min, Integer max) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("value", value);
        m.put("label", label);
        m.put("min", min);
        m.put("max", max);
        return m;
    }

    public static class AnswerError extends IllegalArgumentException {
        public AnswerError(String message) {
            super(message);
        }
    }

    private static class Pick {
        String id;
        String reason;
        List<String> match_points = new ArrayList<>();
        String caution = "";
    }

    private static class LLMResult {
        String summary;
        List<Pick> picks = new ArrayList<>();
    }

    public static List<Map<String, Object>> _load_all_phones_raw() {
        return database_client.loadAllProducts();
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Map<String, Object>> resolve_answers(Map<String, String> answers) {
        Map<String, Map<String, Object>> chosen = new LinkedHashMap<>();
        for (Map<String, Object> q : QUESTIONS) {
            String qId = schemas.asString(q.get("id"));
            String ansVal = answers != null ? answers.get(qId) : null;
            List<Map<String, Object>> options = (List<Map<String, Object>>) q.get("options");
            Map<String, Object> found = null;
            for (Map<String, Object> o : options) {
                if (String.valueOf(o.get("value")).equals(ansVal)) {
                    found = o;
                    break;
                }
            }
            if (found == null) {
                throw new AnswerError("Thiếu hoặc sai đáp án cho câu '" + qId + "'.");
            }
            chosen.put(qId, found);
        }
        return chosen;
    }

    public static Map<String, Object> build_where(
            Map<String, Object> budget, String brand, boolean use_budget, boolean use_brand
    ) {
        List<Map<String, Object>> conds = new ArrayList<>();
        if (use_budget) {
            Integer minVal = schemas.asInt(budget.get("min"));
            Integer maxVal = schemas.asInt(budget.get("max"));
            if (minVal != null && minVal > 0) {
                conds.add(Map.of("price_vnd", Map.of("$gte", (int) (minVal * (1.0 - PRICE_TOLERANCE)))));
            }
            if (maxVal != null && maxVal > 0) {
                conds.add(Map.of("price_vnd", Map.of("$lte", (int) (maxVal * (1.0 + PRICE_TOLERANCE)))));
            }
        }
        if (use_brand && "apple".equals(brand)) {
            conds.add(Map.of("brand", Map.of("$eq", "Apple")));
        } else if (use_brand && "android".equals(brand)) {
            conds.add(Map.of("brand", Map.of("$ne", "Apple")));
        }
        if (conds.isEmpty()) {
            return null;
        }
        return conds.size() == 1 ? conds.get(0) : Map.of("$and", conds);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> _query(List<Double> vec, Map<String, Object> where) {
        if (vec == null || vec.isEmpty()) {
            return Collections.emptyList();
        }
        try {
            Map<String, Object> res = chromadb_client.get_collection().query(List.of(vec), TOP_K, where);
            if (res != null && res.get("ids") instanceof List<?>) {
                List<?> idsOuter = (List<?>) res.get("ids");
                List<?> docsOuter = (List<?>) res.get("documents");
                List<?> metasOuter = (List<?>) res.get("metadatas");
                if (!idsOuter.isEmpty() && idsOuter.get(0) instanceof List<?>) {
                    List<?> ids = (List<?>) idsOuter.get(0);
                    List<?> docs = (List<?>) docsOuter.get(0);
                    List<?> metas = (List<?>) metasOuter.get(0);
                    List<Map<String, Object>> out = new ArrayList<>();
                    for (int i = 0; i < ids.size(); i++) {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("id", ids.get(i));
                        item.put("doc", docs.get(i));
                        item.put("meta", metas.get(i));
                        out.add(item);
                    }
                    return out;
                }
            }
        } catch (Exception e) {
            log.warning("Chroma query lỗi: " + e.getMessage());
        }
        return Collections.emptyList();
    }

    public static List<Map<String, Object>> _local_filter_candidates(
            Map<String, Object> budget, String brand, String usage, String priority
    ) {
        List<Map<String, Object>> phones = _load_all_phones_raw();
        if (phones.isEmpty()) {
            return Collections.emptyList();
        }

        double minPrice = schemas.asDouble(budget.get("min")) != null ? schemas.asDouble(budget.get("min")) : 0.0;
        double maxPrice = schemas.asDouble(budget.get("max")) != null ? schemas.asDouble(budget.get("max")) : Double.POSITIVE_INFINITY;

        List<Map<String, Object>> filtered = new ArrayList<>();
        for (Map<String, Object> p : phones) {
            int price = schemas.asInt(p.get("price_vnd")) != null ? schemas.asInt(p.get("price_vnd")) : 0;
            String pBrand = schemas.nonNullStr(p.get("brand")).toLowerCase();

            // Kiểm tra hãng
            if ("apple".equals(brand) && !"apple".equals(pBrand)) continue;
            if ("android".equals(brand) && "apple".equals(pBrand)) continue;

            // Kiểm tra ngân sách (nới 15%)
            if (price < minPrice * (1.0 - PRICE_TOLERANCE) || price > maxPrice * (1.0 + PRICE_TOLERANCE)) {
                continue;
            }

            String doc = "Sản phẩm: " + p.get("name") + ". Chip: " + p.get("chipset") + ". RAM: " + p.get("ram_gb") + "GB. "
                    + "Camera: " + p.get("camera") + ". Pin: " + p.get("battery_mah") + "mAh (" + p.get("charging") + "). "
                    + "Ưu điểm: " + String.join(", ", schemas.asStringList(p.get("pros"))) + ". "
                    + "Nhược điểm: " + String.join(", ", schemas.asStringList(p.get("cons"))) + ". "
                    + "Tổng quan: " + p.get("summary");

            filtered.add(candidateEntry(p, price, doc));
        }

        // Nếu lọc chặt không ra, mở rộng không giới hạn hãng
        if (filtered.isEmpty()) {
            for (Map<String, Object> p : phones) {
                int price = schemas.asInt(p.get("price_vnd")) != null ? schemas.asInt(p.get("price_vnd")) : 0;
                if (price >= minPrice * 0.8 && price <= maxPrice * 1.3) {
                    String doc = "Sản phẩm: " + p.get("name") + ". Chip: " + p.get("chipset")
                            + ". Ưu điểm: " + String.join(", ", schemas.asStringList(p.get("pros"))) + ".";
                    filtered.add(candidateEntry(p, price, doc));
                }
            }
        }

        // Nếu vẫn chưa có, lấy top 3 bất kỳ gần tầm giá nhất
        if (filtered.isEmpty()) {
            double target = minPrice > 0 ? minPrice : 20_000_000.0;
            List<Map<String, Object>> sortedP = new ArrayList<>(phones);
            sortedP.sort(Comparator.comparingDouble(x -> {
                int p = schemas.asInt(x.get("price_vnd")) != null ? schemas.asInt(x.get("price_vnd")) : 0;
                return Math.abs(p - target);
            }));
            for (int i = 0; i < Math.min(3, sortedP.size()); i++) {
                Map<String, Object> p = sortedP.get(i);
                int price = schemas.asInt(p.get("price_vnd")) != null ? schemas.asInt(p.get("price_vnd")) : 0;
                filtered.add(candidateEntry(p, price, schemas.nonNullStr(p.get("summary"))));
            }
        }

        return filtered;
    }

    private static Map<String, Object> candidateEntry(Map<String, Object> p, int price, String doc) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("name", p.get("name"));
        meta.put("price_vnd", price);
        meta.put("brand", p.get("brand"));
        if (p.get("product_id") != null) {
            meta.put("product_id", p.get("product_id"));
        }
        if (!schemas.nonNullStr(p.get("sku")).isEmpty()) {
            meta.put("sku", schemas.nonNullStr(p.get("sku")));
        }
        if (!schemas.nonNullStr(p.get("image_url")).isEmpty()) {
            meta.put("image_url", schemas.nonNullStr(p.get("image_url")));
        }

        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", p.get("id"));
        entry.put("doc", doc);
        entry.put("meta", meta);
        entry.put("raw", p);
        return entry;
    }

    @SuppressWarnings("unchecked")
    private static LLMResult _ask_gemini(
            List<String> profile, List<Map<String, Object>> candidates, List<String> notes
    ) throws Exception {
        StringBuilder ctx = new StringBuilder();
        for (int i = 0; i < candidates.size(); i++) {
            if (i > 0) ctx.append("\n\n");
            Map<String, Object> c = candidates.get(i);
            ctx.append("id=").append(c.get("id")).append("\n").append(c.get("doc"));
        }
        StringBuilder prompt = new StringBuilder("Nhu cầu của khách:\n- ").append(String.join("\n- ", profile));
        if (!notes.isEmpty()) {
            prompt.append("\n\nĐã nới tiêu chí so với yêu cầu ban đầu: ").append(String.join(" ", notes));
        }
        prompt.append("\n\nDanh sách máy ứng viên:\n").append(ctx);

        Map<String, Object> pickSchema = new LinkedHashMap<>();
        pickSchema.put("type", "OBJECT");
        pickSchema.put("properties", Map.of(
                "id", Map.of("type", "STRING"),
                "reason", Map.of("type", "STRING"),
                "match_points", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")),
                "caution", Map.of("type", "STRING")
        ));
        pickSchema.put("required", List.of("id", "reason", "match_points", "caution"));

        Map<String, Object> responseSchema = new LinkedHashMap<>();
        responseSchema.put("type", "OBJECT");
        responseSchema.put("properties", Map.of(
                "summary", Map.of("type", "STRING"),
                "picks", Map.of("type", "ARRAY", "items", pickSchema)
        ));
        responseSchema.put("required", List.of("summary", "picks"));

        Map<String, Object> genConfig = new LinkedHashMap<>();
        genConfig.put("temperature", 0.2);
        genConfig.put("responseMimeType", "application/json");
        genConfig.put("responseSchema", responseSchema);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("systemInstruction", Map.of("parts", List.of(Map.of("text", ADVISOR_PROMPT))));
        payload.put("contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", prompt.toString())))));
        payload.put("generationConfig", genConfig);

        String url = GEMINI_BASE_URL + "/models/" + config.settings.GEMINI_MODEL
                + ":generateContent?key=" + config.settings.GEMINI_API_KEY;

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(schemas.Json.stringify(payload), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> resp = chromadb_client.get_genai_client()
                .send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) {
            throw new RuntimeException("Gemini HTTP " + resp.statusCode() + ": " + resp.body());
        }

        Map<String, Object> bodyJson = schemas.Json.parseObject(resp.body());
        List<?> cands = (List<?>) bodyJson.get("candidates");
        Map<String, Object> cand0 = (Map<String, Object>) cands.get(0);
        Map<String, Object> content = (Map<String, Object>) cand0.get("content");
        List<?> parts = (List<?>) content.get("parts");
        String jsonText = schemas.asString(((Map<String, Object>) parts.get(0)).get("text"));

        Map<String, Object> parsed = schemas.Json.parseObject(jsonText);
        LLMResult result = new LLMResult();
        result.summary = schemas.nonNullStr(parsed.get("summary"));
        Object rawPicks = parsed.get("picks");
        if (rawPicks instanceof List<?>) {
            for (Object item : (List<?>) rawPicks) {
                Map<String, Object> pm = (Map<String, Object>) item;
                Pick p = new Pick();
                p.id = schemas.nonNullStr(pm.get("id"));
                p.reason = schemas.nonNullStr(pm.get("reason"));
                p.match_points = schemas.asStringList(pm.get("match_points"));
                p.caution = schemas.nonNullStr(pm.get("caution"));
                result.picks.add(p);
            }
        }
        return result;
    }

    private static CompletableFuture<Boolean> _inStock(String name) {
        return tools.check_availability(name).handle((r, ex) -> {
            if (ex == null && r != null && r.get("in_stock") instanceof Boolean) {
                return (Boolean) r.get("in_stock");
            }
            return true;
        });
    }

    // ---------- API chính ----------
    @SuppressWarnings("unchecked")
    public static CompletableFuture<schemas.AdvisorResponse> recommend(Map<String, String> answers) {
        Map<String, Map<String, Object>> chosen = resolve_answers(answers);

        List<String> profile = new ArrayList<>();
        for (Map<String, Object> q : QUESTIONS) {
            String qId = schemas.asString(q.get("id"));
            profile.add(q.get("short") + ": " + chosen.get(qId).get("label"));
        }

        Map<String, Object> budget = chosen.get("budget");
        String brand = schemas.asString(chosen.get("brand").get("value"));
        String usage = schemas.asString(chosen.get("usage").get("value"));
        String priority = schemas.asString(chosen.get("priority").get("value"));
        String brandLabel = "apple".equals(brand) ? "iPhone" : "Android";

        return CompletableFuture.supplyAsync(() -> {
            List<Map<String, Object>> candidates = Collections.emptyList();
            List<String> notes = new ArrayList<>();
            Set<String> seen = new HashSet<>();

            if (!database_client.isUsingDatabaseCatalog()) {
                String queryText = chosen.get("usage").get("label") + ". Ưu tiên " + chosen.get("priority").get("label") + ".";
                List<Double> vec = chromadb_client.embed_query(queryText).join();

                if (vec != null && !vec.isEmpty()) {
                    Object[][] attempts = new Object[][]{
                            {true, true, null},
                            {true, false, "Chưa có máy " + brandLabel + " đúng tầm giá nên mình mở rộng sang hãng khác."},
                            {false, true, "Chưa có máy đúng tầm giá nên mình gợi ý các máy " + brandLabel + " sát nhất."},
                            {false, false, "Chưa có máy đúng tầm giá nên mình gợi ý các máy sát nhu cầu nhất."}
                    };
                    for (Object[] attempt : attempts) {
                        boolean useBudget = (Boolean) attempt[0];
                        boolean useBrand = (Boolean) attempt[1];
                        String note = (String) attempt[2];
                        Map<String, Object> where = build_where(budget, brand, useBudget, useBrand);
                        String key = schemas.Json.stringify(where);
                        if (!seen.add(key)) {
                            continue;
                        }
                        candidates = _query(vec, where);
                        if (!candidates.isEmpty()) {
                            if (note != null) {
                                notes.add(note);
                            }
                            break;
                        }
                    }
                }
            }

            if (candidates.isEmpty()) {
                candidates = _local_filter_candidates(budget, brand, usage, priority);
                boolean hasApple = false;
                for (Map<String, Object> c : candidates) {
                    Map<String, Object> meta = (Map<String, Object>) c.get("meta");
                    if ("Apple".equals(meta.get("brand"))) {
                        hasApple = true;
                        break;
                    }
                }
                if ("apple".equals(brand) && !hasApple) {
                    notes.add("Không có mẫu iPhone đúng phân khúc giá này, gợi ý các mẫu Android tối ưu nhất.");
                }
            }

            if (candidates.isEmpty()) {
                return new schemas.AdvisorResponse(
                        "Hiện chưa có sản phẩm nào để gợi ý trong tầm giá này.",
                        Collections.emptyList(),
                        notes,
                        profile
                );
            }

            Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
            for (Map<String, Object> c : candidates) {
                byId.put(schemas.asString(c.get("id")), c);
            }

            String summary = "";
            List<Pick> picks = new ArrayList<>();

            String apiKey = config.settings.GEMINI_API_KEY;
            if (apiKey != null && apiKey.trim().length() > 10) {
                try {
                    LLMResult llm = _ask_gemini(profile, candidates, notes);
                    summary = llm.summary;
                    Set<String> seenIds = new HashSet<>();
                    for (Pick p : llm.picks) {
                        if (byId.containsKey(p.id) && seenIds.add(p.id)) {
                            picks.add(p);
                            if (picks.size() >= 3) break;
                        }
                    }
                } catch (Exception e) {
                    log.warning("Gemini AI tư vấn lỗi: " + e.getMessage() + ". Chuyển sang tư vấn quy tắc thông minh.");
                }
            }

            if (picks.isEmpty()) {
                Map<String, Map<String, Object>> allSpecs = new HashMap<>();
                for (Map<String, Object> p : _load_all_phones_raw()) {
                    allSpecs.put(schemas.asString(p.get("id")), p);
                }
                String usageLower = schemas.nonNullStr(chosen.get("usage").get("label")).toLowerCase();
                String priorityLower = schemas.nonNullStr(chosen.get("priority").get("label")).toLowerCase();
                String budgetLower = schemas.nonNullStr(chosen.get("budget").get("label")).toLowerCase();

                int limit = Math.min(3, candidates.size());
                for (int i = 0; i < limit; i++) {
                    Map<String, Object> c = candidates.get(i);
                    String cid = schemas.asString(c.get("id"));
                    Map<String, Object> pSpec = allSpecs.getOrDefault(cid, Collections.emptyMap());
                    List<String> pros = schemas.asStringList(pSpec.get("pros"));
                    if (pros.isEmpty()) pros = List.of("Hiệu năng tốt", "Thiết kế đẹp");
                    List<String> cons = schemas.asStringList(pSpec.get("cons"));
                    if (cons.isEmpty()) cons = List.of("Giá khá cao");

                    Pick pick = new Pick();
                    pick.id = cid;
                    pick.reason = "Lựa chọn lý tưởng cho nhu cầu " + usageLower
                            + " và ưu tiên " + priorityLower
                            + " trong tầm ngân sách " + budgetLower + ".";
                    pick.match_points = pros.subList(0, Math.min(3, pros.size()));
                    pick.caution = cons.isEmpty() ? "" : cons.get(0);
                    picks.add(pick);
                }
                summary = "Dựa trên ngân sách " + budgetLower + " và nhu cầu " + usageLower
                        + ", TECH-MART đã chọn lọc " + picks.size() + " mẫu máy tối ưu nhất dành cho bạn.";
            }

            List<CompletableFuture<Boolean>> stockFutures = new ArrayList<>();
            for (Pick p : picks) {
                Map<String, Object> meta = (Map<String, Object>) byId.get(p.id).get("meta");
                stockFutures.add(_inStock(schemas.nonNullStr(meta.get("name"))));
            }
            CompletableFuture.allOf(stockFutures.toArray(new CompletableFuture[0])).join();

            List<schemas.Recommendation> recs = new ArrayList<>();
            for (int i = 0; i < picks.size(); i++) {
                Pick p = picks.get(i);
                Map<String, Object> meta = (Map<String, Object>) byId.get(p.id).get("meta");
                String prodName = schemas.nonNullStr(meta.get("name"));
                Map<String, Object> dbMatch = meta.get("product_id") == null
                        ? database_client.findProductByQuery(prodName)
                        : null;

                String resolvedId = (dbMatch != null && dbMatch.get("id") != null)
                        ? String.valueOf(dbMatch.get("id"))
                        : p.id;
                Object rawPid = meta.get("product_id") != null
                        ? meta.get("product_id")
                        : (dbMatch != null ? dbMatch.get("product_id") : null);
                Long productId = rawPid instanceof Number ? ((Number) rawPid).longValue() : null;
                String sku = meta.get("sku") != null
                        ? schemas.nonNullStr(meta.get("sku"))
                        : (dbMatch != null ? schemas.nonNullStr(dbMatch.get("sku")) : null);
                String imageUrl = meta.get("image_url") != null
                        ? schemas.nonNullStr(meta.get("image_url"))
                        : (dbMatch != null ? schemas.nonNullStr(dbMatch.get("image_url")) : null);

                boolean inStock = stockFutures.get(i).join();
                recs.add(new schemas.Recommendation(
                        resolvedId,
                        productId,
                        sku,
                        imageUrl,
                        prodName,
                        schemas.asInt(meta.get("price_vnd")),
                        p.reason,
                        p.match_points,
                        p.caution,
                        inStock
                ));
            }
            return new schemas.AdvisorResponse(summary, recs, notes, profile);
        });
    }

    private static synchronized void _append(String line) throws IOException {
        Path parent = FEEDBACK_PATH.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(
                FEEDBACK_PATH,
                line + "\n",
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND
        );
    }

    public static CompletableFuture<Void> save_feedback(schemas.FeedbackRequest fb) {
        return CompletableFuture.runAsync(() -> {
            database_client.saveAdvisorFeedback(fb);

            Map<String, Object> record = new LinkedHashMap<>();
            record.put("ts", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")));
            record.putAll(fb.toMap());
            try {
                _append(schemas.Json.stringify(record));
            } catch (IOException e) {
                throw new RuntimeException("Không thể ghi feedback: " + e.getMessage(), e);
            }
        });
    }
}
