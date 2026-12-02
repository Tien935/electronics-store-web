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