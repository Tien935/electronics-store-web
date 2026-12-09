CREATE DATABASE IF NOT EXISTS electronics_order_db
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE electronics_order_db;

CREATE TABLE IF NOT EXISTS vouchers (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    code VARCHAR(50) NOT NULL UNIQUE,
    title VARCHAR(200) NOT NULL,
    discount_type VARCHAR(30) NOT NULL,
    discount_value DECIMAL(15, 2) NOT NULL,
    min_order_amount DECIMAL(15, 2) NOT NULL DEFAULT 0.00,
    max_discount_amount DECIMAL(15, 2),
    usage_limit INT NOT NULL,
    used_count INT NOT NULL DEFAULT 0,
    start_date DATETIME NOT NULL,
    end_date DATETIME NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    first_order_only TINYINT(1) NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS orders (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_code VARCHAR(50) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    customer_name VARCHAR(150) NOT NULL,
    customer_phone VARCHAR(30) NOT NULL,
    customer_email VARCHAR(191),
    shipping_address VARCHAR(500) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    payment_method VARCHAR(30) NOT NULL,
    payment_status VARCHAR(30) NOT NULL DEFAULT 'UNPAID',
    voucher_code VARCHAR(50),
    total_amount DECIMAL(15, 2) NOT NULL,
    discount_amount DECIMAL(15, 2) NOT NULL DEFAULT 0.00,
    final_amount DECIMAL(15, 2) NOT NULL,
    note TEXT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS order_items (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    product_code VARCHAR(100),
    sku VARCHAR(100),
    product_name VARCHAR(255) NOT NULL,
    product_image VARCHAR(500),
    variant_name VARCHAR(150),
    imei VARCHAR(100),
    unit_price DECIMAL(15, 2) NOT NULL,
    quantity INT NOT NULL,
    total_price DECIMAL(15, 2) NOT NULL,

    CONSTRAINT fk_order_items_order
        FOREIGN KEY (order_id) REFERENCES orders(id)
            ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS order_status_history (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    previous_status VARCHAR(30),
    current_status VARCHAR(30) NOT NULL,
    action_event VARCHAR(50) NOT NULL,
    reason VARCHAR(500),
    changed_by VARCHAR(150),
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_order_status_history_order
        FOREIGN KEY (order_id) REFERENCES orders(id)
            ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS payments (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    order_code VARCHAR(50) NOT NULL,
    payment_method VARCHAR(30) NOT NULL,
    transaction_ref VARCHAR(100) NOT NULL UNIQUE,
    amount DECIMAL(15, 2) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'UNPAID',
    payment_url TEXT,
    bank_code VARCHAR(50),
    response_code VARCHAR(50),
    raw_payload TEXT,
    paid_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT fk_payments_order
        FOREIGN KEY (order_id) REFERENCES orders(id)
            ON DELETE CASCADE
);

CREATE INDEX idx_orders_user_id ON orders(user_id);
CREATE INDEX idx_orders_status ON orders(status);
CREATE INDEX idx_orders_created_at ON orders(created_at);
CREATE INDEX idx_order_items_order_id ON order_items(order_id);
CREATE INDEX idx_order_status_history_order_id ON order_status_history(order_id);
CREATE INDEX idx_payments_order_id ON payments(order_id);
CREATE INDEX idx_vouchers_status_dates ON vouchers(status, start_date, end_date);

INSERT IGNORE INTO vouchers (
    code, title, discount_type, discount_value, min_order_amount,
    max_discount_amount, usage_limit, used_count, start_date, end_date, status, first_order_only
) VALUES
    ('GIAM10', 'Giảm 10% tối đa 1.000.000đ cho đơn từ 5.000.000đ', 'PERCENTAGE', 10.00, 5000000.00, 1000000.00, 200, 0, '2026-01-01 00:00:00', '2027-12-31 23:59:59', 'ACTIVE', 0),
    ('LANDAU10', 'Ưu đãi khách hàng mới giảm 10% tối đa 1.000.000đ', 'PERCENTAGE', 10.00, 0.00, 1000000.00, 500, 0, '2026-01-01 00:00:00', '2027-12-31 23:59:59', 'ACTIVE', 1),
    ('GIAM500K', 'Giảm trực tiếp 500.000đ cho đơn từ 10.000.000đ', 'FIXED_AMOUNT', 500000.00, 10000000.00, NULL, 100, 0, '2026-01-01 00:00:00', '2027-12-31 23:59:59', 'ACTIVE', 0);
