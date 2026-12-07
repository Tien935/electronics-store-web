package app.db;

import app.config;
import app.models.schemas;

import java.io.IOException;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Đọc sản phẩm từ MySQL (electronics_catalog_db) / catalog-service (:8082) / phones_spec.json
 * -> embedding -> nạp vào ChromaDB.
 */
public class seed_data {

    public static String phone_to_document(schemas.ProductSpec p, String description) {
        NumberFormat nf = NumberFormat.getIntegerInstance(Locale.US);
        String priceStr = nf.format(p.price_vnd);
        StringBuilder sb = new StringBuilder();
        sb.append(p.name);
        if (!p.brand.isEmpty()) {
            sb.append(" (").append(p.brand).append(")");
        }
        sb.append(". Giá niêm yết ").append(priceStr).append(" VND. ");
        if (!p.os.isEmpty()) sb.append("Hệ điều hành: ").append(p.os).append(". ");
        if (!p.chipset.isEmpty()) sb.append("Chip: ").append(p.chipset).append(". ");
        if (p.ram_gb > 0) sb.append("RAM ").append(p.ram_gb).append("GB. ");
        if (!p.storage_gb.isEmpty()) {
            String storageStr = p.storage_gb.stream().map(String::valueOf).collect(Collectors.joining(", "));
            sb.append("Bộ nhớ: ").append(storageStr).append("GB. ");
        }
        if (!p.display.isEmpty()) sb.append("Màn hình: ").append(p.display).append(". ");
        if (!p.camera.isEmpty()) sb.append("Camera: ").append(p.camera).append(". ");
        if (p.battery_mah > 0) sb.append("Pin ").append(p.battery_mah).append("mAh, ").append(p.charging).append(". ");
        if (!p.pros.isEmpty()) sb.append("Ưu điểm: ").append(String.join("; ", p.pros)).append(". ");
        if (!p.cons.isEmpty()) sb.append("Nhược điểm: ").append(String.join("; ", p.cons)).append(". ");
        String summaryText = (description != null && !description.isBlank()) ? description : p.summary;
        if (!summaryText.isEmpty()) sb.append("Mô tả: ").append(summaryText);
        return sb.toString().trim();
    }

    public static int seed(boolean reset) throws IOException {
        if (reset) {
            try {
                chromadb_client.get_chroma_client().delete_collection(config.settings.CHROMA_COLLECTION);
            } catch (Exception ignored) {
            }
        }

        database_client.invalidateCatalogCache();
        List<Map<String, Object>> items = database_client.loadAllProducts();
        if (items.isEmpty()) {
            return 0;
        }

        List<String> ids = new ArrayList<>();
        List<String> docs = new ArrayList<>();
        List<Map<String, Object>> metadatas = new ArrayList<>();

        for (Map<String, Object> item : items) {
            schemas.ProductSpec p = schemas.ProductSpec.fromMap(item);
            ids.add(p.id);
            docs.add(phone_to_document(p, schemas.nonNullStr(item.get("description"))));

            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("name", p.name);
            meta.put("brand", p.brand);
            meta.put("price_vnd", p.price_vnd);
            if (item.get("product_id") != null) {
                meta.put("product_id", item.get("product_id"));
            }
            if (!schemas.nonNullStr(item.get("sku")).isEmpty()) {
                meta.put("sku", schemas.nonNullStr(item.get("sku")));
            }
            if (!schemas.nonNullStr(item.get("image_url")).isEmpty()) {
                meta.put("image_url", schemas.nonNullStr(item.get("image_url")));
            }
            metadatas.add(meta);
        }

        List<List<Double>> vectors = chromadb_client.embed_documents(docs);
        chromadb_client.get_collection().upsert(ids, docs, vectors, metadatas);
        return items.size();
    }

    public static void main(String[] args) throws IOException {
        boolean reset = Arrays.asList(args).contains("--reset");
        int n = seed(reset);
        System.out.println("Đã nạp " + n + " sản phẩm vào ChromaDB.");
    }
}
