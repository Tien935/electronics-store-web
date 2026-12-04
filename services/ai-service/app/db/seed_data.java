package app.db;

import app.config;
import app.models.schemas;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Đọc data/phones_spec.json -> embedding -> nạp vào ChromaDB.
 *
 * Chạy: java app.db.seed_data          (thêm/cập nhật)
 *       java app.db.seed_data --reset  (xoá collection rồi nạp lại)
 */
public class seed_data {

    public static String phone_to_document(schemas.ProductSpec p) {
        NumberFormat nf = NumberFormat.getIntegerInstance(Locale.US);
        String priceStr = nf.format(p.price_vnd);
        String storageStr = p.storage_gb.stream()
                .map(String::valueOf)
                .collect(Collectors.joining(", "));
        String prosStr = String.join("; ", p.pros);
        String consStr = String.join("; ", p.cons);

        return p.name + " (" + p.brand + "). Giá tham khảo " + priceStr + " VND. "
                + "Hệ điều hành: " + p.os + ". Chip: " + p.chipset + ". RAM " + p.ram_gb + "GB. "
                + "Bộ nhớ: " + storageStr + "GB. "
                + "Màn hình: " + p.display + ". Camera: " + p.camera + ". "
                + "Pin " + p.battery_mah + "mAh, " + p.charging + ". "
                + "Ưu điểm: " + prosStr + ". Nhược điểm: " + consStr + ". "
                + "Tóm tắt: " + p.summary;
    }

    public static int seed(boolean reset) throws IOException {
        if (reset) {
            try {
                chromadb_client.get_chroma_client().delete_collection(config.settings.CHROMA_COLLECTION);
            } catch (Exception ignored) {
            }
        }

        String rawJson = Files.readString(Path.of(config.settings.PHONES_SPEC_PATH), StandardCharsets.UTF_8);
        List<Map<String, Object>> items = schemas.Json.parseObjectList(rawJson);

        List<schemas.ProductSpec> phones = new ArrayList<>();
        for (Map<String, Object> item : items) {
            phones.add(schemas.ProductSpec.fromMap(item));
        }

        List<String> ids = new ArrayList<>();
        List<String> docs = new ArrayList<>();
        List<Map<String, Object>> metadatas = new ArrayList<>();

        for (schemas.ProductSpec p : phones) {
            ids.add(p.id);
            docs.add(phone_to_document(p));
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("name", p.name);
            meta.put("brand", p.brand);
            meta.put("price_vnd", p.price_vnd);
            metadatas.add(meta);
        }

        List<List<Double>> vectors = chromadb_client.embed_documents(docs);
        chromadb_client.get_collection().upsert(ids, docs, vectors, metadatas);
        return phones.size();
    }

    public static void main(String[] args) throws IOException {
        boolean reset = Arrays.asList(args).contains("--reset");
        int n = seed(reset);
        System.out.println("Đã nạp " + n + " sản phẩm vào ChromaDB.");
    }
}
