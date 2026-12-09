# Order, Payment & Voucher Service (`order-service`)

Microservice quản lý **Đơn hàng (Order)**, **Thanh toán (Payment)** và **Mã khuyến mãi (Voucher)** cho hệ thống TECH-MART.

## 1. Công nghệ sử dụng
- Java 21, Spring Boot 4.1.2
- Spring Web MVC, Spring Security (OAuth2 Resource Server - JWT HS256)
- Spring JDBC (`JdbcTemplate`) + MySQL 8
- Spring Cloud Netflix Eureka Client
- VNPAY Sandbox (HMAC-SHA512), VietQR, MoMo Sandbox, COD

## 2. Yêu cầu & Khởi tạo Database
1. Cài đặt **JDK 21** và **MySQL 8** (mặc định kết nối `localhost:3307`, database `electronics_order_db`).
2. Chạy script khởi tạo bảng và dữ liệu voucher mẫu:
   ```sql
   SOURCE database/order-schema.sql;
   ```
3. Các biến môi trường có thể tùy chỉnh (xem thêm `src/main/resources/application.properties`):
   - `DB_HOST` (mặc định `localhost`), `DB_PORT` (`3307`), `DB_NAME` (`electronics_order_db`)
   - `DB_USERNAME` (`root`), `DB_PASSWORD` (`root`)
   - `EUREKA_URL` (`http://localhost:8761/eureka/`)
   - `JWT_SECRET` (chuỗi Base64 ≥ 32 byte, khớp với `identity-service`, issuer `identity-service`)
   - `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET`, `VNPAY_PAY_URL`, `VNPAY_RETURN_URL`
   - `PAYMENT_MOCK_CONFIRM_ENABLED` (mặc định `true` để demo sandbox; đặt `false` ở môi trường production)

## 3. Chạy ứng dụng & Unit Tests
```bash
# Chạy unit tests
./mvnw test        # hoặc .\mvnw.cmd test trên Windows

# Chạy service (port 8084)
./mvnw spring-boot:run
```

## 4. Danh sách API chính

### Đơn hàng (Order)
| Method | Endpoint | Quyền | Mô tả |
|---|---|---|---|
| `POST` | `/api/orders` | Authenticated | Tạo đơn hàng mới (áp voucher nếu có, tạo bản ghi payment) |
| `GET` | `/api/orders/my` | Authenticated | Danh sách đơn hàng của người dùng hiện tại |
| `GET` | `/api/orders/{id}` | Chủ đơn / Staff / Admin | Xem chi tiết đơn hàng, sản phẩm, lịch sử trạng thái & thanh toán |
| `GET` | `/api/orders/code/{orderCode}` | Chủ đơn / Staff / Admin | Tra cứu đơn hàng theo mã đơn |
| `POST` | `/api/orders/{id}/cancel` | Chủ đơn / Staff / Admin | Hủy đơn đang ở trạng thái `PENDING` (hoàn lại lượt dùng voucher) |
| `GET` | `/api/staff/orders`, `/api/admin/orders` | Staff / Admin | Danh sách toàn bộ đơn hàng (lọc theo `status`, `keyword`) |
| `PATCH` | `/api/staff/orders/{id}/status`, `/api/admin/orders/{id}/status` | Staff / Admin | Cập nhật trạng thái theo luồng hợp lệ và gắn IMEI sản phẩm |

Luồng chuyển trạng thái hợp lệ:
`PENDING` → `CONFIRMED` / `PROCESSING` / `CANCELLED` → `SHIPPING` → `DELIVERED` → `REFUNDED`

### Thanh toán (Payment)
| Method | Endpoint | Quyền | Mô tả |
|---|---|---|---|
| `POST` | `/api/payments/create` | Chủ đơn / Staff / Admin | Tạo URL thanh toán VNPAY / MoMo hoặc mã VietQR |
| `GET` | `/api/payments/order/{orderId}` | Chủ đơn / Staff / Admin | Xem thông tin thanh toán của đơn hàng |
| `POST` | `/api/payments/{orderId}/confirm-mock` | Chủ đơn / Staff / Admin | Xác nhận thanh toán giả lập (chỉ hoạt động khi bật `PAYMENT_MOCK_CONFIRM_ENABLED=true`) |
| `GET` | `/api/payments/vnpay/return` | Public | Callback trả về từ VNPAY (xác thực chữ ký HMAC-SHA512 & đối chiếu số tiền) |
| `GET/POST` | `/api/payments/vnpay/ipn` | Public | IPN nhận kết quả giao dịch từ VNPAY |

### Mã khuyến mãi (Voucher)
| Method | Endpoint | Quyền | Mô tả |
|---|---|---|---|
| `GET` | `/api/vouchers` | Public | Danh sách voucher đang hoạt động |
| `GET` | `/api/vouchers/validate?code=&orderAmount=` | Public (có JWT nếu check đơn đầu tiên) | Kiểm tra và tính số tiền giảm |
| `GET` | `/api/admin/vouchers` | Admin | Danh sách tất cả voucher |
| `POST` | `/api/admin/vouchers` | Admin | Tạo voucher mới |
| `PUT` | `/api/admin/vouchers/{id}` | Admin | Cập nhật voucher |
| `DELETE` | `/api/admin/vouchers/{id}` | Admin | Xóa voucher |
