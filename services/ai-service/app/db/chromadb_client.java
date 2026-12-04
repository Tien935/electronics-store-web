package app.db;

import app.config;
import app.models.schemas;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Khởi tạo ChromaDB + hàm embedding (Gemini REST API) kèm cơ chế tự phục hồi.
 */
public class chromadb_client {

    private static final Logger log = Logger.getLogger(chromadb_client.class.getName());
    private static final String GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";

    private static volatile HttpClient httpClient;
    private static volatile ChromaClient chromaClient;

    public static HttpClient get_genai_client() {
        if (httpClient == null) {
            synchronized (chromadb_client.class) {
                if (httpClient == null) {
                    httpClient = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(10))
                            .build();
                }
            }
        }
        return httpClient;
    }

    public static ChromaClient get_chroma_client() {
        if (chromaClient == null) {
            synchronized (chromadb_client.class) {
                if (chromaClient == null) {
                    String host = config.settings.CHROMA_HOST;
                    if (host != null && !host.isBlank()) {
                        chromaClient = new HttpChromaClient(host.trim(), config.settings.CHROMA_PORT);
                    } else {
                        chromaClient = new LocalChromaClient();
                    }
                }
            }
        }
        return chromaClient;
    }

    public static ChromaCollection get_collection() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("hnsw:space", "cosine");
        return get_chroma_client().get_or_create_collection(config.settings.CHROMA_COLLECTION, metadata);
    }

    /**
     * Dùng cho seed (đồng bộ). API giới hạn ~100 văn bản mỗi lần gọi.
     */
    @SuppressWarnings("unchecked")
    public static List<List<Double>> embed_documents(List<String> texts) {
        List<List<Double>> out = new ArrayList<>();
        String apiKey = config.settings.GEMINI_API_KEY;
        String model = config.settings.EMBEDDING_MODEL;
        int dim = config.settings.EMBEDDING_DIM;

        for (int i = 0; i < texts.size(); i += 50) {
            List<String> batch = texts.subList(i, Math.min(i + 50, texts.size()));
            try {
                if (apiKey == null || apiKey.isBlank()) {
                    throw new IllegalStateException("Thiếu GEMINI_API_KEY");
                }
                List<Map<String, Object>> requests = new ArrayList<>();
                for (String text : batch) {
                    Map<String, Object> part = new LinkedHashMap<>();
                    part.put("text", text);
                    Map<String, Object> content = new LinkedHashMap<>();
                    content.put("parts", List.of(part));

                    Map<String, Object> reqItem = new LinkedHashMap<>();
                    reqItem.put("model", "models/" + model);
                    reqItem.put("content", content);
                    reqItem.put("taskType", "RETRIEVAL_DOCUMENT");
                    reqItem.put("outputDimensionality", dim);
                    requests.add(reqItem);
                }

                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("requests", requests);

                String url = GEMINI_BASE_URL + "/models/" + model + ":batchEmbedContents?key=" + apiKey;
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(30))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(schemas.Json.stringify(payload), StandardCharsets.UTF_8))
                        .build();

                HttpResponse<String> resp = get_genai_client().send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() != 200) {
                    throw new RuntimeException("HTTP " + resp.statusCode() + ": " + resp.body());
                }

                Map<String, Object> json = schemas.Json.parseObject(resp.body());
                Object embeddingsObj = json.get("embeddings");
                if (!(embeddingsObj instanceof List<?>)) {
                    throw new RuntimeException("Phản hồi thiếu trường embeddings");
                }
                for (Object embItem : (List<?>) embeddingsObj) {
                    Map<String, Object> embMap = (Map<String, Object>) embItem;
                    List<Double> vec = toDoubleList(embMap.get("values"));
                    out.add(vec);
                }
            } catch (Exception e) {
                log.warning("Lỗi embed_documents từ Gemini API: " + e.getMessage() + ". Dùng fallback vector.");
                for (int j = 0; j < batch.size(); j++) {
                    out.add(new ArrayList<>(Collections.nCopies(dim, 0.0)));
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    public static CompletableFuture<List<Double>> embed_query(String text) {
        String apiKey = config.settings.GEMINI_API_KEY;
        if (apiKey == null || apiKey.trim().length() <= 10) {
            return CompletableFuture.completedFuture(Collections.emptyList());
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                String model = config.settings.EMBEDDING_MODEL;
                int dim = config.settings.EMBEDDING_DIM;

                Map<String, Object> part = new LinkedHashMap<>();
                part.put("text", text);
                Map<String, Object> content = new LinkedHashMap<>();
                content.put("parts", List.of(part));

                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("model", "models/" + model);
                payload.put("content", content);
                payload.put("taskType", "RETRIEVAL_QUERY");
                payload.put("outputDimensionality", dim);

                String url = GEMINI_BASE_URL + "/models/" + model + ":embedContent?key=" + apiKey;
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(15))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(schemas.Json.stringify(payload), StandardCharsets.UTF_8))
                        .build();

                HttpResponse<String> resp = get_genai_client().send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() != 200) {
                    throw new RuntimeException("HTTP " + resp.statusCode());
                }
                Map<String, Object> json = schemas.Json.parseObject(resp.body());
                Object embObj = json.get("embedding");
                if (embObj instanceof Map<?, ?>) {
                    return toDoubleList(((Map<String, Object>) embObj).get("values"));
                }
                return Collections.emptyList();
            } catch (Exception e) {
                log.warning("Lỗi embed_query: " + e.getMessage() + ". Trả về vector rỗng để trigger keyword fallback.");
                return Collections.emptyList();
            }
        });
    }

    private static List<Double> toDoubleList(Object obj) {
        List<Double> list = new ArrayList<>();
        if (obj instanceof List<?>) {
            for (Object v : (List<?>) obj) {
                Double d = schemas.asDouble(v);
                list.add(d != null ? d : 0.0);
            }
        }
        return list;
    }

    // =========================================================================
    // Giao diện ChromaClient & ChromaCollection
    // =========================================================================
    public interface ChromaClient {
        ChromaCollection get_or_create_collection(String name, Map<String, Object> metadata);
        void delete_collection(String name);
    }

    public interface ChromaCollection {
        int count();
        void upsert(List<String> ids, List<String> documents, List<List<Double>> embeddings, List<Map<String, Object>> metadatas);
        Map<String, Object> query(List<List<Double>> query_embeddings, int n_results, Map<String, Object> where);
    }

    // Triển khai nội bộ trong bộ nhớ (Cosine distance) khi chạy standalone không có Chroma server
    public static class LocalChromaClient implements ChromaClient {
        private final Map<String, LocalCollection> collections = new ConcurrentHashMap<>();

        @Override
        public ChromaCollection get_or_create_collection(String name, Map<String, Object> metadata) {
            return collections.computeIfAbsent(name, k -> new LocalCollection());
        }

        @Override
        public void delete_collection(String name) {
            collections.remove(name);
        }
    }

    public static class LocalCollection implements ChromaCollection {
        private static class Entry {
            String id;
            String document;
            List<Double> embedding;
            Map<String, Object> metadata;
        }

        private final Map<String, Entry> store = new ConcurrentHashMap<>();

        @Override
        public int count() {
            return store.size();
        }

        @Override
        public void upsert(List<String> ids, List<String> documents, List<List<Double>> embeddings, List<Map<String, Object>> metadatas) {
            for (int i = 0; i < ids.size(); i++) {
                Entry e = new Entry();
                e.id = ids.get(i);
                e.document = documents.get(i);
                e.embedding = embeddings != null && i < embeddings.size() ? embeddings.get(i) : Collections.emptyList();
                e.metadata = metadatas != null && i < metadatas.size() ? metadatas.get(i) : Collections.emptyMap();
                store.put(e.id, e);
            }
        }

        @Override
        public Map<String, Object> query(List<List<Double>> query_embeddings, int n_results, Map<String, Object> where) {
            Map<String, Object> res = new LinkedHashMap<>();
            if (query_embeddings == null || query_embeddings.isEmpty() || store.isEmpty()) {
                res.put("ids", List.of(Collections.emptyList()));
                res.put("documents", List.of(Collections.emptyList()));
                res.put("metadatas", List.of(Collections.emptyList()));
                res.put("distances", List.of(Collections.emptyList()));
                return res;
            }
            List<Double> qVec = query_embeddings.get(0);
            if (isZeroVector(qVec)) {
                res.put("ids", List.of(Collections.emptyList()));
                res.put("documents", List.of(Collections.emptyList()));
                res.put("metadatas", List.of(Collections.emptyList()));
                res.put("distances", List.of(Collections.emptyList()));
                return res;
            }

            List<ScoredEntry> scored = new ArrayList<>();
            for (Entry e : store.values()) {
                if (where != null && !matchesWhere(e.metadata, where)) {
                    continue;
                }
                if (isZeroVector(e.embedding)) {
                    continue;
                }
                double dist = cosineDistance(qVec, e.embedding);
                scored.add(new ScoredEntry(e, dist));
            }
            scored.sort(Comparator.comparingDouble(s -> s.distance));

            int limit = Math.min(n_results, scored.size());
            List<String> ids = new ArrayList<>();
            List<String> docs = new ArrayList<>();
            List<Map<String, Object>> metas = new ArrayList<>();
            List<Double> dists = new ArrayList<>();
            for (int i = 0; i < limit; i++) {
                ScoredEntry se = scored.get(i);
                ids.add(se.entry.id);
                docs.add(se.entry.document);
                metas.add(se.entry.metadata);
                dists.add(se.distance);
            }
            res.put("ids", List.of(ids));
            res.put("documents", List.of(docs));
            res.put("metadatas", List.of(metas));
            res.put("distances", List.of(dists));
            return res;
        }

        private static class ScoredEntry {
            final Entry entry;
            final double distance;
            ScoredEntry(Entry entry, double distance) {
                this.entry = entry;
                this.distance = distance;
            }
        }

        private static boolean isZeroVector(List<Double> v) {
            if (v == null || v.isEmpty()) return true;
            for (Double d : v) {
                if (d != null && Math.abs(d) > 1e-12) return false;
            }
            return true;
        }

        private static double cosineDistance(List<Double> a, List<Double> b) {
            int len = Math.min(a.size(), b.size());
            double dot = 0.0, normA = 0.0, normB = 0.0;
            for (int i = 0; i < len; i++) {
                double va = a.get(i);
                double vb = b.get(i);
                dot += va * vb;
                normA += va * va;
                normB += vb * vb;
            }
            if (normA == 0.0 || normB == 0.0) return 1.0;
            return 1.0 - (dot / (Math.sqrt(normA) * Math.sqrt(normB)));
        }

        @SuppressWarnings("unchecked")
        private static boolean matchesWhere(Map<String, Object> meta, Map<String, Object> where) {
            if (where == null || where.isEmpty()) return true;
            if (where.containsKey("$and")) {
                Object listObj = where.get("$and");
                if (listObj instanceof List<?>) {
                    for (Object sub : (List<?>) listObj) {
                        if (sub instanceof Map<?, ?> && !matchesWhere(meta, (Map<String, Object>) sub)) {
                            return false;
                        }
                    }
                }
                return true;
            }
            for (Map.Entry<String, Object> entry : where.entrySet()) {
                String field = entry.getKey();
                Object val = meta.get(field);
                Object cond = entry.getValue();
                if (cond instanceof Map<?, ?>) {
                    Map<String, Object> opMap = (Map<String, Object>) cond;
                    for (Map.Entry<String, Object> op : opMap.entrySet()) {
                        String operator = op.getKey();
                        Object target = op.getValue();
                        if ("$eq".equals(operator)) {
                            if (!String.valueOf(target).equals(String.valueOf(val))) return false;
                        } else if ("$ne".equals(operator)) {
                            if (String.valueOf(target).equals(String.valueOf(val))) return false;
                        } else if ("$gte".equals(operator)) {
                            Double dv = schemas.asDouble(val);
                            Double dt = schemas.asDouble(target);
                            if (dv == null || dt == null || dv < dt) return false;
                        } else if ("$lte".equals(operator)) {
                            Double dv = schemas.asDouble(val);
                            Double dt = schemas.asDouble(target);
                            if (dv == null || dt == null || dv > dt) return false;
                        }
                    }
                } else {
                    if (!String.valueOf(cond).equals(String.valueOf(val))) return false;
                }
            }
            return true;
        }
    }

    // Triển khai kết nối HTTP tới ChromaDB server (khi cấu hình CHROMA_HOST)
    public static class HttpChromaClient implements ChromaClient {
        private final String baseUrl;
        private final LocalChromaClient fallback = new LocalChromaClient();

        public HttpChromaClient(String host, int port) {
            this.baseUrl = "http://" + host + ":" + port + "/api/v1";
        }

        @Override
        public ChromaCollection get_or_create_collection(String name, Map<String, Object> metadata) {
            try {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("name", name);
                body.put("metadata", metadata);
                body.put("get_or_create", true);

                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/collections"))
                        .timeout(Duration.ofSeconds(3))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(schemas.Json.stringify(body), StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> resp = get_genai_client().send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                    Map<String, Object> colJson = schemas.Json.parseObject(resp.body());
                    String colId = schemas.asString(colJson.get("id"));
                    if (colId != null && !colId.isEmpty()) {
                        return new HttpChromaCollection(baseUrl, colId);
                    }
                }
            } catch (Exception e) {
                log.warning("Không mở được ChromaDB HTTP (" + baseUrl + "), dùng LocalChromaClient: " + e.getMessage());
            }
            return fallback.get_or_create_collection(name, metadata);
        }

        @Override
        public void delete_collection(String name) {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/collections/" + name))
                        .timeout(Duration.ofSeconds(3))
                        .DELETE()
                        .build();
                get_genai_client().send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            } catch (Exception ignored) {
            }
            fallback.delete_collection(name);
        }
    }

    public static class HttpChromaCollection implements ChromaCollection {
        private final String baseUrl;
        private final String collectionId;

        public HttpChromaCollection(String baseUrl, String collectionId) {
            this.baseUrl = baseUrl;
            this.collectionId = collectionId;
        }

        @Override
        public int count() {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/collections/" + collectionId + "/count"))
                        .timeout(Duration.ofSeconds(3))
                        .GET()
                        .build();
                HttpResponse<String> resp = get_genai_client().send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() == 200) {
                    return Integer.parseInt(resp.body().trim());
                }
            } catch (Exception ignored) {
            }
            return 0;
        }

        @Override
        public void upsert(List<String> ids, List<String> documents, List<List<Double>> embeddings, List<Map<String, Object>> metadatas) {
            try {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("ids", ids);
                body.put("documents", documents);
                body.put("embeddings", embeddings);
                body.put("metadatas", metadatas);

                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/collections/" + collectionId + "/upsert"))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(schemas.Json.stringify(body), StandardCharsets.UTF_8))
                        .build();
                get_genai_client().send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            } catch (Exception e) {
                log.warning("Chroma upsert lỗi: " + e.getMessage());
            }
        }

        @Override
        public Map<String, Object> query(List<List<Double>> query_embeddings, int n_results, Map<String, Object> where) {
            try {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("query_embeddings", query_embeddings);
                body.put("n_results", n_results);
                if (where != null && !where.isEmpty()) {
                    body.put("where", where);
                }
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/collections/" + collectionId + "/query"))
                        .timeout(Duration.ofSeconds(5))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(schemas.Json.stringify(body), StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> resp = get_genai_client().send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() == 200) {
                    return schemas.Json.parseObject(resp.body());
                }
            } catch (Exception e) {
                log.warning("Chroma query lỗi: " + e.getMessage());
            }
            return Collections.emptyMap();
        }
    }
}
