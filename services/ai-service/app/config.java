package app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cấu hình trung tâm cho TECH-MART AI Service (đọc từ .env và biến môi trường).
 */
public class config {

    public static final Path BASE_DIR = resolveBaseDir();

    private static Path resolveBaseDir() {
        Path cwd = Paths.get("").toAbsolutePath().normalize();
        if (Files.exists(cwd.resolve("data").resolve("phones_spec.json"))) {
            return cwd;
        }
        Path nested = cwd.resolve("ai-service");
        if (Files.exists(nested.resolve("data").resolve("phones_spec.json"))) {
            return nested;
        }
        Path servicesNested = cwd.resolve("services").resolve("ai-service");
        if (Files.exists(servicesNested.resolve("data").resolve("phones_spec.json"))) {
            return servicesNested;
        }
        Path fallback = Paths.get("D:\\JVNC\\JVNC\\services\\ai-service");
        if (Files.exists(fallback)) {
            return fallback;
        }
        return cwd;
    }

    public static class Settings {
        private final Map<String, String> envFileValues;

        // Gemini
        public final String GEMINI_API_KEY;
        public final String GEMINI_MODEL;
        public final String EMBEDDING_MODEL;
        public final int EMBEDDING_DIM;

        // Cổng riêng của AI Service (Tránh tuyệt đối trùng với 8080-8084)
        public final int PORT;
        public final String CORS_ORIGINS;

        // ChromaDB (Vector Store RAG)
        public final String CHROMA_HOST;
        public final int CHROMA_PORT;
        public final String CHROMA_PATH;
        public final String CHROMA_COLLECTION;
        public final int RAG_TOP_K;
        public final double RAG_MAX_DISTANCE;

        // Dữ liệu tri thức nội bộ
        public final String PHONES_SPEC_PATH;

        // =========================================================================
        // KẾT NỐI TỚI CÁC MICROSERVICES KHÁC (BẢO ĐẢM KHÔNG XUNG ĐỘT CỔNG)
        // =========================================================================
        public final String GATEWAY_URL;          // Spring Cloud Gateway (8080)
        public final String IDENTITY_SERVICE_URL; // User & Xác thực JWT (8081)
        public final String CATALOG_SERVICE_URL;  // Danh mục sản phẩm & Giá (8082)
        public final String INVENTORY_SERVICE_URL;// Kho hàng & Tồn kho chi nhánh (8083)
        public final String ORDER_SERVICE_URL;    // Đơn hàng & Giỏ hàng (8084)
        public final String DISCOVERY_SERVER_URL; // Eureka Service Discovery (8761)
        public final String FRONTEND_URL;         // Next.js Storefront (3000)

        // =========================================================================
        // KẾT NỐI MYSQL DATABASE
        // =========================================================================
        public final boolean DB_ENABLED;
        public final String DB_HOST;
        public final int DB_PORT;
        public final String DB_USER;
        public final String DB_PASSWORD;
        public final String DB_CATALOG_NAME;
        public final String DB_INVENTORY_NAME;
        public final String DB_ORDER_NAME;
        public final String DB_AI_NAME;
        public final int CHAT_TTL_MINUTES;

        // Chế độ dữ liệu dự phòng khi service khác chưa khởi chạy
        public final boolean USE_MOCK_INVENTORY;

        public Settings() {
            this.envFileValues = loadDotEnv(BASE_DIR.resolve(".env"));

            this.GEMINI_API_KEY = getEnv("GEMINI_API_KEY", "");
            this.GEMINI_MODEL = getEnv("GEMINI_MODEL", "gemini-3.5-flash-lite");
            this.EMBEDDING_MODEL = getEnv("EMBEDDING_MODEL", "gemini-embedding-001");
            this.EMBEDDING_DIM = getEnvInt("EMBEDDING_DIM", 768);

            this.PORT = getEnvInt("PORT", 8085);
            this.CORS_ORIGINS = getEnv(
                    "CORS_ORIGINS",
                    "http://localhost:3000,http://localhost:8080,http://127.0.0.1:3000,http://localhost:3001"
            );

            this.CHROMA_HOST = getEnv("CHROMA_HOST", "");
            this.CHROMA_PORT = getEnvInt("CHROMA_PORT", 8000);
            this.CHROMA_PATH = getEnv("CHROMA_PATH", BASE_DIR.resolve("data").resolve("chroma_storage").toString());
            this.CHROMA_COLLECTION = getEnv("CHROMA_COLLECTION", "phones");
            this.RAG_TOP_K = getEnvInt("RAG_TOP_K", 4);
            this.RAG_MAX_DISTANCE = getEnvDouble("RAG_MAX_DISTANCE", 0.85);

            this.PHONES_SPEC_PATH = getEnv("PHONES_SPEC_PATH", BASE_DIR.resolve("data").resolve("phones_spec.json").toString());

            this.GATEWAY_URL = getEnv("GATEWAY_URL", "http://localhost:8080");
            this.IDENTITY_SERVICE_URL = getEnv("IDENTITY_SERVICE_URL", "http://localhost:8081");
            this.CATALOG_SERVICE_URL = getEnv("CATALOG_SERVICE_URL", "http://localhost:8082");
            this.INVENTORY_SERVICE_URL = getEnv("INVENTORY_SERVICE_URL", "http://localhost:8083");
            this.ORDER_SERVICE_URL = getEnv("ORDER_SERVICE_URL", "http://localhost:8084");
            this.DISCOVERY_SERVER_URL = getEnv("DISCOVERY_SERVER_URL", "http://localhost:8761");
            this.FRONTEND_URL = getEnv("FRONTEND_URL", "http://localhost:3000");

            this.DB_ENABLED = getEnvBool("DB_ENABLED", true);
            this.DB_HOST = getEnv("DB_HOST", "localhost");
            this.DB_PORT = getEnvInt("DB_PORT", 3306);
            this.DB_USER = getEnv("DB_USER", "root");
            this.DB_PASSWORD = getEnv("DB_PASSWORD", "");
            this.DB_CATALOG_NAME = getEnv("DB_CATALOG_NAME", "electronics_catalog_db");
            this.DB_INVENTORY_NAME = getEnv("DB_INVENTORY_NAME", "electronics_inventory_db");
            this.DB_ORDER_NAME = getEnv("DB_ORDER_NAME", "electronics_order_db");
            this.DB_AI_NAME = getEnv("DB_AI_NAME", "electronics_ai_db");
            this.CHAT_TTL_MINUTES = getEnvInt("CHAT_TTL_MINUTES", 5);

            this.USE_MOCK_INVENTORY = getEnvBool("USE_MOCK_INVENTORY", true);
        }

        public List<String> cors_origin_list() {
            List<String> list = new ArrayList<>();
            if (CORS_ORIGINS == null || CORS_ORIGINS.isEmpty()) {
                return list;
            }
            for (String origin : CORS_ORIGINS.split(",")) {
                String trimmed = origin.trim();
                if (!trimmed.isEmpty()) {
                    list.add(trimmed);
                }
            }
            return list;
        }

        private String getEnv(String key, String defaultValue) {
            String sysVal = System.getenv(key);
            if (sysVal != null) {
                return sysVal;
            }
            String fileVal = envFileValues.get(key);
            return fileVal != null ? fileVal : defaultValue;
        }

        private int getEnvInt(String key, int defaultValue) {
            String val = getEnv(key, "").trim();
            if (val.isEmpty()) {
                return defaultValue;
            }
            try {
                return Integer.parseInt(val);
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }

        private double getEnvDouble(String key, double defaultValue) {
            String val = getEnv(key, "").trim();
            if (val.isEmpty()) {
                return defaultValue;
            }
            try {
                return Double.parseDouble(val);
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }

        private boolean getEnvBool(String key, boolean defaultValue) {
            String val = getEnv(key, "").trim().toLowerCase();
            if (val.isEmpty()) {
                return defaultValue;
            }
            return "true".equals(val) || "1".equals(val) || "yes".equals(val);
        }

        private static Map<String, String> loadDotEnv(Path envPath) {
            Map<String, String> map = new HashMap<>();
            if (!Files.exists(envPath)) {
                return map;
            }
            try {
                List<String> lines = Files.readAllLines(envPath, StandardCharsets.UTF_8);
                for (String rawLine : lines) {
                    String line = rawLine.trim();
                    if (line.isEmpty() || line.startsWith("#")) {
                        continue;
                    }
                    int eqIdx = line.indexOf('=');
                    if (eqIdx <= 0) {
                        continue;
                    }
                    String k = line.substring(0, eqIdx).trim();
                    String v = line.substring(eqIdx + 1).trim();
                    if ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'"))) {
                        if (v.length() >= 2) {
                            v = v.substring(1, v.length() - 1);
                        }
                    }
                    map.put(k, v);
                }
            } catch (IOException ignored) {
            }
            return map;
        }
    }

    public static final Settings settings = new Settings();
}
