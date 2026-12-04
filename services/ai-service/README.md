# 🤖 AI Service — TECH-MART

> **Microservice tư vấn thông minh** · Java 21 (JDK Standard Library) · Gemini AI · ChromaDB RAG · SSE Streaming  
> Cổng mặc định: **`:8085`**

---

## 📋 Mục lục

- [Tổng quan](#-tổng-quan)
- [Sơ đồ cổng & Kết nối](#-sơ-đồ-cổng--kết-nối-liên-microservices-tránh-xung-đột)
- [Cấu trúc thư mục](#-cấu-trúc-thư-mục)
- [Cài đặt & Khởi chạy](#-cài-đặt--khởi-chạy)
- [Chạy kiểm thử (Test)](#-chạy-kiểm-thử-test)
- [Cấu hình .env](#-cấu-hình-env)
- [API Endpoints](#-api-endpoints)
- [Luồng xử lý RAG](#-luồng-xử-lý-rag)
- [Chạy Docker](#-chạy-docker)
- [Troubleshooting](#-troubleshooting)

---

## 📌 Tổng quan

`ai-service` là microservice **Java thuần (JDK 21 LTS)** không phụ thuộc thư viện ngoài, xử lý toàn bộ tính năng AI của hệ thống TECH-MART:

| Tính năng | Mô tả |
|-----------|-------|
| **Chat SSE Streaming** | Trả lời câu hỏi tư vấn sản phẩm theo thời gian thực qua Server-Sent Events |
| **Tư vấn 4 bước (Advisor Quiz)** | Nhận bộ trả lời (ngân sách / nhu cầu / hãng / ưu tiên) → gợi ý top 3 sản phẩm phù hợp nhất |
| **RAG (Retrieval-Augmented Generation)** | Tìm kiếm vector (ChromaDB HTTP hoặc bộ vector cosine nội bộ) + Gemini REST API |
| **Kiểm tra tồn kho** | Tự động gọi `inventory-service` (`:8083`) và fallback mock 150 chi nhánh (Hà Nội, TP.HCM, Đà Nẵng...) |
| **Fallback thông minh** | Tự động hoạt động mượt mà ngay cả khi không có `GEMINI_API_KEY` hoặc các service khác chưa bật |

---

## 🔌 Sơ đồ cổng & Kết nối liên Microservices (Tránh xung đột)

`ai-service` được gán cố định tại cổng **`8085`**, hoàn toàn cách ly và không trùng với bất kỳ service nào trong hệ thống:

```
                                  ┌────────────────────────┐
                                  │  Discovery Server      │
                                  │  (Eureka :8761)        │
                                  └──────────▲─────────────┘
                                             │
                                  ┌──────────┴─────────────┐
                                  │  Spring Cloud Gateway  │
                                  │  (:8080)               │
                                  └──────────▲─────────────┘
                                             │
      ┌──────────────────┬───────────────────┼───────────────────┬──────────────────┐
      │                  │                   │                   │                  │
┌─────▼──────────┐ ┌─────▼──────────┐  ┌─────▼──────────┐  ┌─────▼──────────┐ ┌─────▼──────────┐
│identity-service│ │catalog-service │  │inventory-service│ │ order-service  │ │   ai-service     │
│  (Port :8081)  │ │  (Port :8082)  │  │  (Port :8083)  │  │ (Port :8084)   │ │  (Port :8085)  │
└────────────────┘ └────────┬───────┘  └────────┬───────┘  └────────┬───────┘ └─────▲──────────┘
                            │                   │                   │               │
                            └───────────────────┼───────────────────┴───────────────┘
                                                │ (Gọi HTTP REST lấy dữ liệu thật)
                                       Khi các service khác
                                         chạy xong cổng
```

### Bảng phân bổ cổng toàn hệ thống:

| Cổng | Microservice | Công nghệ | Nhiệm vụ đối với AI Service | Trạng thái kết nối |
|:---:|:---|:---|:---|:---:|
| **`:8085`** | **ai-service** | Java 21 (`HttpServer`) | Cổng riêng của AI, cung cấp API Chat & Tư vấn | ✅ **Cố định, không trùng** |
| **`:3000`** | **frontend** | Next.js 16 | Gọi trực tiếp `:8085` hoặc qua Gateway | ✅ **Đã kết nối & CORS** |
| **`:8080`** | **api-gateway** | Spring Cloud | Route `/api/ai/**` chuyển tiếp sang `:8085` | ✅ **Đã định tuyến** |
| **`:8081`** | **identity-service** | Spring Boot | Xác thực khách hàng & hạng thành viên (S-Member) | 🔌 **Đã nối sẵn trong code** |
| **`:8082`** | **catalog-service** | Spring Boot | Cung cấp giá bán & thông số sản phẩm thời gian thực | 🔌 **Đã nối sẵn trong code** |
| **`:8083`** | **inventory-service** | Spring Boot | Cung cấp số lượng tồn kho theo từng chi nhánh/thành phố | 🔌 **Đã nối sẵn trong code** |
| **`:8084`** | **order-service** | Spring Boot | Tra cứu tình trạng & tiến độ đơn hàng | 🔌 **Đã nối sẵn trong code** |
| **`:8761`** | **discovery-server** | Netflix Eureka | Service Registry quản lý địa chỉ microservices | 🔌 **Đã nối sẵn URL** |

> 💡 **Cơ chế tự động phát hiện (Auto-fallback):**  
> Trong [app/core/tools.java](app/core/tools.java), AI Service **luôn tự động thăm dò cổng thật trước** (timeout 1 giây). Khi đồng đội bật bất kỳ service nào (`:8081`, `:8082`, `:8083`, `:8084`), AI Service tự động lấy dữ liệu thật ngay mà không cần sửa code. Nếu service chưa bật, AI tự động dùng dữ liệu nội bộ để hệ thống không bị lỗi.

### Kiểm tra sức khỏe toàn bộ cổng:
Truy cập `http://localhost:8085/ports` (hoặc `/api/v1/ports`) để xem bảng chẩn đoán trực tiếp trạng thái kết nối của từng cổng trong cluster.

---

## 📂 Cấu trúc thư mục

```
ai-service/
├── app/
│   ├── main.java                  # HTTP Server (:8085), CORS, định tuyến 3 prefix
│   ├── config.java                # Đọc cấu hình từ .env và biến môi trường
│   ├── api/
│   │   └── v1/
│   │       ├── chat.java          # POST /chat/stream (SSE) & POST /chat
│   │       └── advisor.java       # GET /advisor/questions, POST /recommend, POST /feedback
│   ├── core/
│   │   ├── rag_engine.java        # Pipeline RAG: embed → ChromaDB/Local → Gemini stream
│   │   ├── advisor.java           # Logic tư vấn 4 bước + Gemini JSON structured output
│   │   └── tools.java             # Kết nối microservices & mock inventory 150 chi nhánh
│   ├── db/
│   │   ├── chromadb_client.java   # Gemini Embedding + ChromaDB HTTP / Local Vector Store
│   │   └── seed_data.java         # Nạp phones_spec.json vào vector store khi khởi động
│   └── models/
│       └── schemas.java           # DTOs (ChatRequest, AdvisorResponse...) & Json parser
├── data/
│   ├── phones_spec.json           # 9 mẫu điện thoại phủ đầy đủ phân khúc giá
│   └── feedback.jsonl             # Log phản hồi người dùng (tự tạo khi có feedback)
├── tests/
│   └── test_rag.java              # Unit test & Integration test đo độ trễ stream
├── .env.example                   # Mẫu cấu hình môi trường
├── .gitignore
├── Dockerfile                     # Build & chạy bằng eclipse-temurin:21-jdk
└── docker-compose.yml
```

---

## 🚀 Cài đặt & Khởi chạy

### Yêu cầu
- **JDK 21 LTS**
- **Không cần** Maven, Gradle, Python hay cài thêm thư viện ngoài.
- *(Tuỳ chọn)* Docker Desktop — nếu muốn chạy đóng gói bằng container.

### Bước 1 — Cấu hình `.env` (tùy chọn)

Nếu muốn dùng **Gemini AI thật**, copy `.env.example` thành `.env` rồi điền `GEMINI_API_KEY`:

```powershell
# Windows PowerShell
Copy-Item .env.example .env
```

```bash
# Linux / macOS
cp .env.example .env
```

*(Nếu bỏ qua bước này, service vẫn chạy bình thường bằng bộ tư vấn & tìm kiếm nội bộ từ `data/phones_spec.json`.)*

### Bước 2 — Biên dịch mã nguồn Java

```powershell
# Windows PowerShell (trong thư mục ai-service)
$files = Get-ChildItem -Path "app", "tests" -Filter "*.java" -Recurse | ForEach-Object { $_.FullName }
javac -encoding UTF-8 -d out $files
```

```bash
# Linux / macOS (trong thư mục ai-service)
find app tests -name "*.java" > sources.txt
javac -encoding UTF-8 -d out @sources.txt
rm sources.txt
```

> Nếu máy chưa thêm `javac` vào `PATH` (ví dụ cài qua IntelliJ IDEA), thay `javac` và `java` bằng đường dẫn đầy đủ, ví dụ:  
> `"C:\Users\DELL\.jdks\jdk-21.0.13.1+2\bin\javac.exe"`

### Bước 3 — Khởi chạy server

```bash
java -Dfile.encoding=UTF-8 -cp out app.main
```

### Kiểm tra hoạt động

```text
http://localhost:8085/health   →  {"status":"ok","service":"ai-service","port":8085,...}
http://localhost:8085/ports    →  Trạng thái kết nối tới các cổng 3000, 8080–8084, 8761
http://localhost:8085/         →  Danh sách các endpoints
```

### Chạy nhanh trong IntelliJ IDEA
1. Mở thư mục `ai-service` trong IntelliJ IDEA và chọn **JDK 21** (**File → Project Structure → SDK**).
2. Mở `app/main.java` và bấm nút **Run ▶** ở `public static void main`.

---

## 🧪 Chạy kiểm thử (Test)

### 1. Chạy Unit Test (không cần bật server)

```bash
java -Dfile.encoding=UTF-8 -cp out tests.test_rag
```

Kiểm tra:
- `test_tool_inventory_mock`: tra cứu tồn kho `iPhone 15 Pro Max` tại Hà Nội và fallback sản phẩm ngoài danh mục.
- `test_tool_price_mock`: tra cứu giá `xiaomi 14`.

### 2. Chạy cả Integration Test (cần server `:8085` đang chạy)

- **Terminal 1** — bật server:
  ```bash
  java -Dfile.encoding=UTF-8 -cp out app.main
  ```
- **Terminal 2** — chạy test kèm cờ `--integration`:
  ```bash
  java -Dfile.encoding=UTF-8 -cp out tests.test_rag --integration
  ```

---

## ⚙️ Cấu hình `.env`

```env
# ── GEMINI AI ──────────────────────────────────────────
GEMINI_API_KEY=your_gemini_key_here   # Lấy tại https://ai.google.dev
GEMINI_MODEL=gemini-3.5-flash-lite    # Model LLM (hỗ trợ structured output)
EMBEDDING_MODEL=gemini-embedding-001  # Model nhúng vector
EMBEDDING_DIM=768                     # Chiều vector embedding

# ── SERVER ─────────────────────────────────────────────
PORT=8085
CORS_ORIGINS=http://localhost:3000,http://localhost:8080,http://127.0.0.1:3000,http://localhost:3001

# ── CHROMADB ───────────────────────────────────────────
CHROMA_HOST=          # Để trống → dùng vector store nội bộ
                      # Điền "localhost" → kết nối ChromaDB server qua HTTP
CHROMA_PORT=8000
CHROMA_COLLECTION=phones
RAG_TOP_K=4           # Số tài liệu lấy ra mỗi lần truy vấn vector
RAG_MAX_DISTANCE=0.85 # Ngưỡng khoảng cách (thấp hơn = chính xác hơn)

# ── BACKEND SERVICES ───────────────────────────────────
GATEWAY_URL=http://localhost:8080
IDENTITY_SERVICE_URL=http://localhost:8081
CATALOG_SERVICE_URL=http://localhost:8082
INVENTORY_SERVICE_URL=http://localhost:8083
ORDER_SERVICE_URL=http://localhost:8084
DISCOVERY_SERVER_URL=http://localhost:8761
FRONTEND_URL=http://localhost:3000
USE_MOCK_INVENTORY=true
```

---

## 📡 API Endpoints

Tất cả endpoint hoạt động trên **3 prefix** (tương thích cả gọi thẳng lẫn qua Gateway):

| Prefix | Dùng khi |
|--------|----------|
| `/api/v1/...` | Frontend gọi thẳng `:8085` |
| `/api/ai/...` | Qua Spring Cloud Gateway `:8080` |
| `/...` (không prefix) | Test trực tiếp / tích hợp đơn giản |

### Health & Info

| Method | Path | Mô tả |
|--------|------|-------|
| `GET` | `/health` | Health check — trả trạng thái service |
| `GET` | `/ports` | Kiểm tra kết nối tới các microservice khác |
| `GET` | `/` | Liệt kê tất cả endpoints có sẵn |

### Chat (SSE Streaming)

| Method | Path | Mô tả |
|--------|------|-------|
| `GET` | `/api/v1/chat/welcome` | Lấy lời chào, giới thiệu & câu hỏi gợi ý khi mở khung chat |
| `POST` | `/api/v1/chat/stream` | **Chat SSE** — stream `text/event-stream` |
| `POST` | `/api/v1/chat` | Chat không streaming (trả về JSON đầy đủ) |

**Request body:**
```json
{
  "message": "So sánh iPhone 16 Pro Max và Galaxy S24 Ultra",
  "history": [
    {"role": "user", "content": "Câu hỏi trước"},
    {"role": "assistant", "content": "Câu trả lời trước"}
  ]
}
```

**SSE Response events:**
```text
data: {"type":"sources","data":[{"id":"iphone_16_pro_max","name":"iPhone 16 Pro Max","price_vnd":34990000}]}

data: {"type":"tool","data":{"name":"check_inventory","args":{"product_name":"iPhone 16 Pro Max"}}}

data: {"type":"token","data":"Dạ, em đã kiểm tra..."}

data: {"type":"done","data":null}
```

### Advisor (Tư vấn 4 bước)

| Method | Path | Mô tả |
|--------|------|-------|
| `GET` | `/api/v1/advisor/questions` | Lấy danh sách câu hỏi wizard |
| `POST` | `/api/v1/advisor/recommend` | Nhận bộ trả lời → trả top 3 gợi ý |
| `POST` | `/api/v1/advisor/feedback` | Gửi phản hồi (lưu `data/feedback.jsonl`, HTTP 204) |

**Request body `/recommend`:**
```json
{
  "answers": {
    "budget": "10_20",
    "usage": "camera",
    "brand": "android",
    "priority": "display"
  }
}
```

**Giá trị hợp lệ:**

| Câu hỏi | Các lựa chọn |
|---------|-------------|
| `budget` | `under_10` / `10_20` / `20_30` / `over_30` |
| `usage` | `gaming` / `camera` / `work` / `basic` |
| `brand` | `apple` / `android` / `any` |
| `priority` | `battery` / `display` / `performance` / `price` |

---

## 🔄 Luồng xử lý RAG

```text
Client gửi message
      │
      ▼
rag_engine.java
      │
      ├─► embed_query(message)          ← Gemini Embedding REST API
      │         │
      │         ▼
      ├─► ChromaDB / LocalStore.query   ← Tìm tài liệu tương đồng
      │         │
      │         ▼
      ├─► tools.execute_tool(...)       ← Gọi service :8082–:8084 hoặc Mock
      │         │
      │         ▼
      └─► Gemini streamGenerateContent  ← Sinh câu trả lời có nguồn
                │
                ▼
         SSE events → Frontend
         (sources + tool + token + done)

─── Fallback khi chưa có API Key / Gemini hoặc ChromaDB lỗi ───
      │
      └─► _local_search trong phones_spec.json
          → Sinh phản hồi có cấu trúc mượt mà, không lỗi 500
```

---

## 🐳 Chạy Docker

```bash
docker compose up --build
```

Cấu hình `Dockerfile` & `docker-compose.yml`:
- Base image: `eclipse-temurin:21-jdk`
- Tự biên dịch toàn bộ `app/**/*.java` vào `out/` và chạy `app.main`
- Map cổng `8085:8085`
- Mount `./data/phones_spec.json` và `./data/feedback.jsonl`

---

## 🛠️ Troubleshooting

### ❌ `javac` hoặc `java` báo `not recognized`
```text
Chưa có JDK trong biến môi trường PATH.
Cách 1: Thêm thư mục bin của JDK 21 vào PATH (ví dụ: C:\Users\DELL\.jdks\jdk-21.0.13.1+2\bin).
Cách 2: Gọi trực tiếp đường dẫn đầy đủ tới javac.exe / java.exe hoặc chạy trong IntelliJ IDEA.
```

### ❌ Lỗi hiển thị tiếng Việt có dấu trên Windows console
```bash
# Luôn biên dịch với -encoding UTF-8 và chạy với -Dfile.encoding=UTF-8
javac -encoding UTF-8 -d out ...
java -Dfile.encoding=UTF-8 -cp out app.main
```

### ❌ Cổng `8085` đã được sử dụng (`Address already in use`)
```powershell
# Kiểm tra tiến trình đang chiếm cổng 8085 trên Windows
netstat -ano | findstr :8085
# Hoặc đổi PORT=8086 trong file .env
```

### ❌ CORS error trên trình duyệt
```text
Kiểm tra CORS_ORIGINS trong .env có chứa đúng origin của frontend
Ví dụ: CORS_ORIGINS=http://localhost:3000,http://localhost:8080
Khởi động lại service sau khi sửa .env.
```

### ❌ `422` khi gọi `/advisor/recommend`
```text
Kiểm tra body JSON có đủ 4 trường trong answers: budget, usage, brand, priority
và mỗi giá trị đúng với bảng giá trị hợp lệ ở trên.
```

---

## 📦 Thành phần kỹ thuật sử dụng

| Thành phần | Nguồn | Vai trò |
|-----------|-------|---------|
| `com.sun.net.httpserver.HttpServer` | JDK 21 chuẩn | HTTP Server & SSE Streaming trên cổng `:8085` |
| `java.net.http.HttpClient` | JDK 21 chuẩn | Gọi Gemini REST API, ChromaDB HTTP & microservices |
| `java.util.concurrent.CompletableFuture` | JDK 21 chuẩn | Xử lý bất đồng bộ & probe cổng song song |
| `app.models.schemas.Json` | Tự triển khai | Parse & serialize JSON UTF-8 không cần thư viện ngoài |
