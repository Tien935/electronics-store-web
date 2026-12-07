package app.models;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Các mô hình dữ liệu (DTO / Schemas) và bộ xử lý JSON nội bộ không phụ thuộc thư viện ngoài.
 */
public class schemas {

    public static class ValidationException extends IllegalArgumentException {
        public ValidationException(String message) {
            super(message);
        }
    }

    public static class ChatMessage {
        public String role; // "user" | "assistant"
        public String content;

        public ChatMessage() {}

        public ChatMessage(String role, String content) {
            this.role = role;
            this.content = content;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("role", role);
            m.put("content", content);
            return m;
        }

        public static ChatMessage fromMap(Map<String, Object> map) {
            String role = asString(map.get("role"));
            if (!"user".equals(role) && !"assistant".equals(role)) {
                throw new ValidationException("role phải là 'user' hoặc 'assistant'.");
            }
            String content = asString(map.get("content"));
            if (content == null) {
                throw new ValidationException("content là bắt buộc.");
            }
            return new ChatMessage(role, content);
        }
    }

    public static class ChatRequest {
        public String message;
        public List<ChatMessage> history = new ArrayList<>();
        public String session_id;

        public ChatRequest() {}

        public ChatRequest(String message, List<ChatMessage> history, String session_id) {
            this.message = message;
            this.history = history != null ? history : new ArrayList<>();
            this.session_id = session_id;
        }

        @SuppressWarnings("unchecked")
        public static ChatRequest fromMap(Map<String, Object> map) {
            String message = asString(map.get("message"));
            if (message == null || message.isEmpty() || message.length() > 2000) {
                throw new ValidationException("message phải có độ dài từ 1 đến 2000 ký tự.");
            }
            List<ChatMessage> history = new ArrayList<>();
            Object rawHistory = map.get("history");
            if (rawHistory instanceof List<?>) {
                List<?> list = (List<?>) rawHistory;
                if (list.size() > 20) {
                    throw new ValidationException("history tối đa 20 tin nhắn.");
                }
                for (Object item : list) {
                    if (item instanceof Map<?, ?>) {
                        history.add(ChatMessage.fromMap((Map<String, Object>) item));
                    }
                }
            }
            String sessionId = asString(map.get("session_id"));
            return new ChatRequest(message, history, sessionId);
        }
    }

    public static class Source {
        public String id;
        public Long product_id;
        public String sku;
        public String name;
        public Integer price_vnd;
        public String image_url;

        public Source() {}

        public Source(String id, String name, Integer price_vnd) {
            this(id, null, null, name, price_vnd, null);
        }

        public Source(String id, Long product_id, String sku, String name, Integer price_vnd, String image_url) {
            this.id = id;
            this.product_id = product_id;
            this.sku = sku;
            this.name = name;
            this.price_vnd = price_vnd;
            this.image_url = image_url;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            if (product_id != null) m.put("product_id", product_id);
            if (sku != null && !sku.isEmpty()) m.put("sku", sku);
            m.put("name", name);
            m.put("price_vnd", price_vnd);
            if (image_url != null && !image_url.isEmpty()) m.put("image_url", image_url);
            return m;
        }

        public static Source fromMap(Map<String, Object> map) {
            Object rawPid = map.get("product_id");
            Long pid = rawPid instanceof Number ? ((Number) rawPid).longValue() : null;
            return new Source(
                    asString(map.get("id")),
                    pid,
                    asString(map.get("sku")),
                    asString(map.get("name")),
                    asInt(map.get("price_vnd")),
                    asString(map.get("image_url"))
            );
        }
    }

    public static class ChatResponse {
        public String answer;
        public List<Source> sources = new ArrayList<>();

        public ChatResponse() {}

        public ChatResponse(String answer, List<Source> sources) {
            this.answer = answer;
            this.sources = sources != null ? sources : new ArrayList<>();
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("answer", answer);
            List<Map<String, Object>> srcList = new ArrayList<>();
            for (Source s : sources) {
                srcList.add(s.toMap());
            }
            m.put("sources", srcList);
            return m;
        }
    }

    public static class ProductSpec {
        public String id;
        public String name;
        public String brand;
        public int price_vnd;
        public String os;
        public String chipset;
        public int ram_gb;
        public List<Integer> storage_gb = new ArrayList<>();
        public String display;
        public String camera;
        public int battery_mah;
        public String charging;
        public List<String> pros = new ArrayList<>();
        public List<String> cons = new ArrayList<>();
        public String summary;

        public static ProductSpec fromMap(Map<String, Object> map) {
            ProductSpec p = new ProductSpec();
            p.id = nonNullStr(map.get("id"));
            p.name = nonNullStr(map.get("name"));
            p.brand = nonNullStr(map.get("brand"));
            Integer price = asInt(map.get("price_vnd"));
            p.price_vnd = price != null ? price : 0;
            p.os = nonNullStr(map.get("os"));
            p.chipset = nonNullStr(map.get("chipset"));
            Integer ram = asInt(map.get("ram_gb"));
            p.ram_gb = ram != null ? ram : 0;
            p.storage_gb = asIntList(map.get("storage_gb"));
            p.display = nonNullStr(map.get("display"));
            p.camera = nonNullStr(map.get("camera"));
            Integer bat = asInt(map.get("battery_mah"));
            p.battery_mah = bat != null ? bat : 0;
            p.charging = nonNullStr(map.get("charging"));
            p.pros = asStringList(map.get("pros"));
            p.cons = asStringList(map.get("cons"));
            p.summary = nonNullStr(map.get("summary"));
            return p;
        }
    }

    // ---------- Tư vấn theo lựa chọn (advisor) ----------
    public static class AdvisorRequest {
        public Map<String, String> answers = new LinkedHashMap<>();

        @SuppressWarnings("unchecked")
        public static AdvisorRequest fromMap(Map<String, Object> map) {
            AdvisorRequest req = new AdvisorRequest();
            Object raw = map.get("answers");
            if (!(raw instanceof Map<?, ?>)) {
                throw new ValidationException("answers là bắt buộc.");
            }
            for (Map.Entry<?, ?> e : ((Map<?, ?>) raw).entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    req.answers.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                }
            }
            return req;
        }
    }

    public static class Recommendation {
        public String id;
        public Long product_id;
        public String sku;
        public String image_url;
        public String name;
        public Integer price_vnd;
        public String reason;
        public List<String> match_points = new ArrayList<>();
        public String caution = "";
        public boolean in_stock = true;
        public String stock_status = "Còn máy";

        public Recommendation() {}

        public Recommendation(
                String id,
                Long product_id,
                String sku,
                String image_url,
                String name,
                Integer price_vnd,
                String reason,
                List<String> match_points,
                String caution,
                boolean in_stock
        ) {
            this.id = id;
            this.product_id = product_id;
            this.sku = sku;
            this.image_url = image_url;
            this.name = name;
            this.price_vnd = price_vnd;
            this.reason = reason;
            this.match_points = match_points != null ? match_points : new ArrayList<>();
            this.caution = caution != null ? caution : "";
            this.in_stock = in_stock;
            this.stock_status = in_stock ? "Còn máy" : "Hết máy";
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            if (product_id != null) m.put("product_id", product_id);
            if (sku != null && !sku.isEmpty()) m.put("sku", sku);
            if (image_url != null && !image_url.isEmpty()) m.put("image_url", image_url);
            m.put("name", name);
            m.put("price_vnd", price_vnd);
            m.put("reason", reason);
            m.put("match_points", match_points);
            m.put("caution", caution);
            m.put("in_stock", in_stock);
            m.put("stock_status", stock_status);
            return m;
        }
    }

    public static class AdvisorResponse {
        public String summary;
        public List<Recommendation> recommendations = new ArrayList<>();
        public List<String> notes = new ArrayList<>();
        public List<String> profile = new ArrayList<>();

        public AdvisorResponse() {}

        public AdvisorResponse(
                String summary,
                List<Recommendation> recommendations,
                List<String> notes,
                List<String> profile
        ) {
            this.summary = summary;
            this.recommendations = recommendations != null ? recommendations : new ArrayList<>();
            this.notes = notes != null ? notes : new ArrayList<>();
            this.profile = profile != null ? profile : new ArrayList<>();
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("summary", summary);
            List<Map<String, Object>> recs = new ArrayList<>();
            for (Recommendation r : recommendations) {
                recs.add(r.toMap());
            }
            m.put("recommendations", recs);
            m.put("notes", notes);
            m.put("profile", profile);
            return m;
        }
    }

    public static class FeedbackRequest {
        public String product_id;
        public String verdict; // "like" | "dislike"
        public Map<String, String> answers = new LinkedHashMap<>();
        public String comment;

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("product_id", product_id);
            m.put("verdict", verdict);
            m.put("answers", answers);
            m.put("comment", comment);
            return m;
        }

        public static FeedbackRequest fromMap(Map<String, Object> map) {
            String productId = asString(map.get("product_id"));
            String verdict = asString(map.get("verdict"));
            if (productId == null || productId.isEmpty()) {
                throw new ValidationException("product_id là bắt buộc.");
            }
            if (!"like".equals(verdict) && !"dislike".equals(verdict)) {
                throw new ValidationException("verdict phải là 'like' hoặc 'dislike'.");
            }
            String comment = asString(map.get("comment"));
            if (comment != null && comment.length() > 500) {
                throw new ValidationException("comment tối đa 500 ký tự.");
            }
            FeedbackRequest fb = new FeedbackRequest();
            fb.product_id = productId;
            fb.verdict = verdict;
            fb.comment = comment;
            Object rawAnswers = map.get("answers");
            if (rawAnswers instanceof Map<?, ?>) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) rawAnswers).entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        fb.answers.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                    }
                }
            }
            return fb;
        }
    }

    // ---------- Helpers chuyển kiểu ----------
    public static String asString(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    public static String nonNullStr(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    public static Integer asInt(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return Integer.parseInt(String.valueOf(o));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static Double asDouble(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).doubleValue();
        try {
            return Double.parseDouble(String.valueOf(o));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static List<String> asStringList(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof Collection<?>) {
            for (Object item : (Collection<?>) o) {
                if (item != null) {
                    out.add(String.valueOf(item));
                }
            }
        }
        return out;
    }

    public static List<Integer> asIntList(Object o) {
        List<Integer> out = new ArrayList<>();
        if (o instanceof Collection<?>) {
            for (Object item : (Collection<?>) o) {
                Integer v = asInt(item);
                if (v != null) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    // ---------- Bộ parse/serialize JSON thuần Java ----------
    public static class Json {
        private final String src;
        private int pos = 0;

        private Json(String src) {
            this.src = src;
        }

        public static Object parse(String json) {
            if (json == null) {
                return null;
            }
            Json parser = new Json(json);
            parser.skipWhitespace();
            Object val = parser.parseValue();
            parser.skipWhitespace();
            return val;
        }

        @SuppressWarnings("unchecked")
        public static Map<String, Object> parseObject(String json) {
            Object parsed = parse(json);
            if (parsed instanceof Map<?, ?>) {
                return (Map<String, Object>) parsed;
            }
            return Collections.emptyMap();
        }

        @SuppressWarnings("unchecked")
        public static List<Map<String, Object>> parseObjectList(String json) {
            Object parsed = parse(json);
            List<Map<String, Object>> list = new ArrayList<>();
            if (parsed instanceof List<?>) {
                for (Object item : (List<?>) parsed) {
                    if (item instanceof Map<?, ?>) {
                        list.add((Map<String, Object>) item);
                    }
                }
            }
            return list;
        }

        public static String stringify(Object value) {
            StringBuilder sb = new StringBuilder();
            writeValue(value, sb);
            return sb.toString();
        }

        private static void writeValue(Object value, StringBuilder sb) {
            if (value == null) {
                sb.append("null");
            } else if (value instanceof Boolean || value instanceof Number) {
                sb.append(value.toString());
            } else if (value instanceof String) {
                writeString((String) value, sb);
            } else if (value instanceof Map<?, ?>) {
                sb.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                    if (!first) sb.append(',');
                    first = false;
                    writeString(String.valueOf(entry.getKey()), sb);
                    sb.append(':');
                    writeValue(entry.getValue(), sb);
                }
                sb.append('}');
            } else if (value instanceof Collection<?>) {
                sb.append('[');
                boolean first = true;
                for (Object item : (Collection<?>) value) {
                    if (!first) sb.append(',');
                    first = false;
                    writeValue(item, sb);
                }
                sb.append(']');
            } else if (value.getClass().isArray()) {
                sb.append('[');
                int len = java.lang.reflect.Array.getLength(value);
                for (int i = 0; i < len; i++) {
                    if (i > 0) sb.append(',');
                    writeValue(java.lang.reflect.Array.get(value, i), sb);
                }
                sb.append(']');
            } else {
                writeString(value.toString(), sb);
            }
        }

        private static void writeString(String s, StringBuilder sb) {
            sb.append('"');
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"':  sb.append("\\\""); break;
                    case '\\': sb.append("\\\\"); break;
                    case '\b': sb.append("\\b"); break;
                    case '\f': sb.append("\\f"); break;
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default:
                        if (c < 0x20) {
                            sb.append(String.format("\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                }
            }
            sb.append('"');
        }

        private Object parseValue() {
            skipWhitespace();
            if (pos >= src.length()) {
                throw new IllegalArgumentException("JSON rỗng hoặc kết thúc sớm");
            }
            char c = src.charAt(pos);
            switch (c) {
                case '{': return parseObj();
                case '[': return parseArr();
                case '"': return parseStr();
                case 't': expect("true"); return Boolean.TRUE;
                case 'f': expect("false"); return Boolean.FALSE;
                case 'n': expect("null"); return null;
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return parseNum();
                    }
                    throw new IllegalArgumentException("Ký tự JSON không hợp lệ tại vị trí " + pos + ": " + c);
            }
        }

        private Map<String, Object> parseObj() {
            Map<String, Object> map = new LinkedHashMap<>();
            pos++; // '{'
            skipWhitespace();
            if (pos < src.length() && src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (pos < src.length()) {
                skipWhitespace();
                String key = parseStr();
                skipWhitespace();
                if (pos >= src.length() || src.charAt(pos) != ':') {
                    throw new IllegalArgumentException("Thiếu ':' trong JSON object tại " + pos);
                }
                pos++;
                Object val = parseValue();
                map.put(key, val);
                skipWhitespace();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                } else if (pos < src.length() && src.charAt(pos) == '}') {
                    pos++;
                    return map;
                } else {
                    throw new IllegalArgumentException("JSON object không hợp lệ tại " + pos);
                }
            }
            throw new IllegalArgumentException("JSON object chưa đóng");
        }

        private List<Object> parseArr() {
            List<Object> list = new ArrayList<>();
            pos++; // '['
            skipWhitespace();
            if (pos < src.length() && src.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (pos < src.length()) {
                list.add(parseValue());
                skipWhitespace();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                } else if (pos < src.length() && src.charAt(pos) == ']') {
                    pos++;
                    return list;
                } else {
                    throw new IllegalArgumentException("JSON array không hợp lệ tại " + pos);
                }
            }
            throw new IllegalArgumentException("JSON array chưa đóng");
        }

        private String parseStr() {
            if (pos >= src.length() || src.charAt(pos) != '"') {
                throw new IllegalArgumentException("Chuỗi JSON phải bắt đầu bằng '\"' tại " + pos);
            }
            pos++;
            StringBuilder sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= src.length()) {
                        throw new IllegalArgumentException("Escape sequence không đầy đủ");
                    }
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"':  sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/':  sb.append('/'); break;
                        case 'b':  sb.append('\b'); break;
                        case 'f':  sb.append('\f'); break;
                        case 'n':  sb.append('\n'); break;
                        case 'r':  sb.append('\r'); break;
                        case 't':  sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > src.length()) {
                                throw new IllegalArgumentException("Unicode escape không hợp lệ");
                            }
                            String hex = src.substring(pos, pos + 4);
                            pos += 4;
                            sb.append((char) Integer.parseInt(hex, 16));
                            break;
                        default:
                            sb.append(esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Chuỗi JSON chưa đóng");
        }

        private Number parseNum() {
            int start = pos;
            if (src.charAt(pos) == '-') pos++;
            while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            boolean isFloat = false;
            if (pos < src.length() && src.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            }
            if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) pos++;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            }
            String numStr = src.substring(start, pos);
            if (isFloat) {
                return Double.parseDouble(numStr);
            }
            long l = Long.parseLong(numStr);
            if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
                return (int) l;
            }
            return l;
        }

        private void expect(String literal) {
            if (!src.startsWith(literal, pos)) {
                throw new IllegalArgumentException("Mong đợi '" + literal + "' tại " + pos);
            }
            pos += literal.length();
        }

        private void skipWhitespace() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) {
                pos++;
            }
        }
    }
}
