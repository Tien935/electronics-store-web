USE electronics_inventory_db;

CREATE TABLE IF NOT EXISTS product_stocks (
                                              product_id BIGINT PRIMARY KEY,
                                              quantity_on_hand INT NOT NULL DEFAULT 0,
                                              reserved_quantity INT NOT NULL DEFAULT 0,
                                              updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                                              ON UPDATE CURRENT_TIMESTAMP,

                                              CONSTRAINT chk_stock_nonnegative
                                              CHECK (quantity_on_hand >= 0 AND reserved_quantity >= 0),
    CONSTRAINT chk_reserved_not_exceed_stock
    CHECK (reserved_quantity <= quantity_on_hand)
    );
CREATE TABLE IF NOT EXISTS stock_reservations (
                                                  id BIGINT AUTO_INCREMENT PRIMARY KEY,
                                                  order_id BIGINT NOT NULL,
                                                  product_id BIGINT NOT NULL,
                                                  quantity INT NOT NULL,
                                                  status VARCHAR(20) NOT NULL DEFAULT 'RESERVED',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
    ON UPDATE CURRENT_TIMESTAMP,

    CONSTRAINT uq_stock_reservation_order_product
    UNIQUE (order_id, product_id),

    CONSTRAINT fk_stock_reservation_product_stock
    FOREIGN KEY (product_id)
    REFERENCES product_stocks(product_id),

    CONSTRAINT chk_stock_reservation_quantity
    CHECK (quantity > 0),

    CONSTRAINT chk_stock_reservation_status
    CHECK (status IN ('RESERVED', 'RELEASED', 'COMMITTED'))
    );