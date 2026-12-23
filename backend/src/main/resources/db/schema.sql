-- MySQL 8.0.16+ / InnoDB / utf8mb4. Application business timestamps use Asia/Shanghai.
-- The MySQL image's init script reads this file with a latin1 client; without the next line the Chinese
-- seed data (logistics_carrier names) is stored double-encoded.
SET NAMES utf8mb4;
CREATE TABLE seller (
    id BIGINT NOT NULL AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    password_updated_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_seller_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE customer (
    id BIGINT NOT NULL AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    phone VARCHAR(20) NOT NULL,
    location VARCHAR(200) NULL,
    registered_at DATETIME(6) NOT NULL,
    phone_normalized VARCHAR(11) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customer_username (username),
    UNIQUE KEY uk_customer_phone_normalized (phone_normalized),
    KEY idx_customer_registered (registered_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE category (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(80) NOT NULL,
    parent_id BIGINT NULL,
    PRIMARY KEY (id),
    KEY idx_category_parent (parent_id),
    CONSTRAINT fk_category_parent FOREIGN KEY (parent_id) REFERENCES category (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE product (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(200) NOT NULL,
    description TEXT NOT NULL,
    price DECIMAL(10,2) NOT NULL,
    stock LONGTEXT NOT NULL,
    category2_id BIGINT NOT NULL,
    selling_mode VARCHAR(20) NOT NULL DEFAULT 'FIXED_PRICE',
    status VARCHAR(20) NOT NULL,
    freeze_source VARCHAR(20) NULL,
    offline_reason VARCHAR(20) NULL,
    published_at DATETIME(6) NOT NULL,
    status_updated_at DATETIME(6) NULL,
    sold_at DATETIME(6) NULL,
    -- Agent+ catalog (V10, AG-013): one row = one purchasable variant; id is the variant id, sku the merchant code,
    -- spu_code groups the rows of one model. attributes_json is a flat JSON object of single string values
    -- (value shape is checked by the application). updated_at moves on every UPDATE of the row.
    sku VARCHAR(64) NOT NULL DEFAULT (CONCAT('OX-', UUID_SHORT())),
    spu_code VARCHAR(64) NOT NULL DEFAULT (CONCAT('SPU-', UUID_SHORT())),
    attributes_json LONGTEXT NOT NULL DEFAULT ('{}'),
    requires_customization TINYINT(1) NOT NULL DEFAULT 0,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_sku (sku),
    KEY idx_product_category_status (category2_id, status, published_at, id),
    KEY idx_product_status_time (status, published_at, id),
    KEY idx_product_mode_status_time (selling_mode, status, published_at, id),
    KEY idx_product_spu (spu_code, id),
    KEY idx_product_updated (updated_at, id),
    CONSTRAINT fk_product_category2 FOREIGN KEY (category2_id) REFERENCES category (id),
    CONSTRAINT chk_product_sku CHECK (CHAR_LENGTH(TRIM(sku)) > 0 AND sku = TRIM(sku)),
    CONSTRAINT chk_product_spu CHECK (CHAR_LENGTH(TRIM(spu_code)) > 0 AND spu_code = TRIM(spu_code)),
    CONSTRAINT chk_product_attributes CHECK (JSON_VALID(attributes_json) AND JSON_TYPE(attributes_json) = 'OBJECT'),
    CONSTRAINT chk_product_customization CHECK (requires_customization IN (0, 1)),
    CONSTRAINT chk_product_price CHECK (price > 0),
    -- Stock is an unbounded canonical non-negative decimal string (B-003); no int/JS-safe-integer cap.
    CONSTRAINT chk_product_stock CHECK (
        stock <> '' AND stock NOT REGEXP '[^0-9]' AND (stock = '0' OR stock NOT LIKE '0%')),
    CONSTRAINT chk_product_status CHECK (status IN ('ONLINE', 'FROZEN', 'OFFLINE')),
    CONSTRAINT chk_product_selling_mode CHECK (selling_mode IN ('FIXED_PRICE', 'AUCTION')),
    CONSTRAINT chk_product_auction_stock CHECK (selling_mode <> 'AUCTION' OR stock IN ('0', '1')),
    CONSTRAINT chk_product_offline_reason CHECK (offline_reason IS NULL OR offline_reason IN ('AUTO_ZERO', 'MANUAL'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- A product never switches between fixed-price and auction after it is published.
DELIMITER //
CREATE TRIGGER trg_product_selling_mode_immutable BEFORE UPDATE ON product
FOR EACH ROW
BEGIN
  IF NEW.selling_mode <> OLD.selling_mode THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'selling_mode cannot change after publish';
  END IF;
END//
DELIMITER ;

CREATE TABLE product_image (
    id BIGINT NOT NULL AUTO_INCREMENT,
    product_id BIGINT NOT NULL,
    image_path VARCHAR(500) NOT NULL,
    sort_order INT NOT NULL,
    content_type VARCHAR(20) NULL,
    size_bytes BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_image_order (product_id, sort_order),
    CONSTRAINT fk_product_image_product FOREIGN KEY (product_id) REFERENCES product (id),
    CONSTRAINT chk_product_image_order CHECK (sort_order BETWEEN 0 AND 8),
    CONSTRAINT chk_product_image_metadata CHECK (
        (content_type IS NULL AND size_bytes IS NULL) OR
        (content_type IS NOT NULL AND size_bytes IS NOT NULL AND
         content_type IN ('image/jpeg', 'image/png') AND size_bytes BETWEEN 1 AND 5242880)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE purchase_intent (
    id BIGINT NOT NULL AUTO_INCREMENT,
    product_id BIGINT NOT NULL,
    customer_id BIGINT NULL,
    product_name_snapshot VARCHAR(200) NOT NULL,
    buyer_name VARCHAR(100) NOT NULL,
    buyer_phone VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    submitted_at DATETIME(6) NOT NULL,
    queue_seq BIGINT NOT NULL,
    updated_at DATETIME(6) NULL,
    processed_at DATETIME(6) NULL,
    trading_product_id BIGINT GENERATED ALWAYS AS (
        CASE WHEN status = 'IN_TRANSACTION' THEN product_id ELSE NULL END
    ) STORED,
    -- Set by V8 on fixed-price intents closed by challenge B; the original status/snapshot stay as they were.
    legacy_closed_at DATETIME(6) NULL,
    legacy_close_reason VARCHAR(40) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_intent_trading_product (trading_product_id),
    UNIQUE KEY uk_intent_product_seq (product_id, queue_seq),
    KEY idx_intent_product_status_seq (product_id, status, queue_seq),
    KEY idx_intent_customer_status_time (customer_id, status, submitted_at),
    KEY idx_intent_legacy_customer (customer_id, legacy_closed_at, submitted_at),
    KEY idx_intent_legacy_product (product_id, legacy_closed_at, submitted_at),
    CONSTRAINT chk_intent_legacy_close CHECK (
        (legacy_closed_at IS NULL AND legacy_close_reason IS NULL) OR
        (legacy_closed_at IS NOT NULL AND legacy_close_reason IS NOT NULL)),
    CONSTRAINT fk_intent_product FOREIGN KEY (product_id) REFERENCES product (id),
    CONSTRAINT fk_intent_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT chk_intent_status CHECK (status IN
        ('QUEUING', 'IN_TRANSACTION', 'SUCCESS', 'FAILED', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE trade_attempt (
    id BIGINT NOT NULL AUTO_INCREMENT,
    intent_id BIGINT NOT NULL,
    started_at DATETIME(6) NOT NULL,
    finished_at DATETIME(6) NULL,
    result VARCHAR(10) NULL,
    fail_action VARCHAR(10) NULL,
    open_intent_id BIGINT GENERATED ALWAYS AS (
        CASE WHEN finished_at IS NULL THEN intent_id ELSE NULL END
    ) STORED,
    legacy_closed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_attempt_open_intent (open_intent_id),
    KEY idx_attempt_intent_time (intent_id, started_at, id),
    CONSTRAINT fk_attempt_intent FOREIGN KEY (intent_id) REFERENCES purchase_intent (id),
    CONSTRAINT chk_attempt_legacy_close CHECK (
        legacy_closed_at IS NULL OR (finished_at IS NULL AND result IS NULL AND fail_action IS NULL)),
    CONSTRAINT chk_attempt_completion CHECK (
        (finished_at IS NULL AND result IS NULL AND fail_action IS NULL)
        OR (finished_at IS NOT NULL AND result IS NOT NULL AND finished_at >= started_at AND
            ((result = 'SUCCESS' AND fail_action IS NULL) OR
             (result = 'FAILED' AND fail_action IS NOT NULL AND fail_action IN ('REQUEUE','DISCARD'))))
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE order_history (
    id BIGINT NOT NULL AUTO_INCREMENT,
    intent_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    product_name_snapshot VARCHAR(200) NOT NULL,
    submitted_at DATETIME(6) NOT NULL,
    status VARCHAR(20) NOT NULL,
    transacted_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_history_intent (intent_id),
    KEY idx_order_history_customer_time (customer_id, transacted_at, id),
    CONSTRAINT fk_order_history_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT chk_order_history_terminal CHECK (status IN ('SUCCESS', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE product_status_event (
    id BIGINT NOT NULL AUTO_INCREMENT,
    product_id BIGINT NOT NULL,
    trade_attempt_id BIGINT NULL,
    event_type VARCHAR(30) NOT NULL,
    from_status VARCHAR(20) NULL,
    to_status VARCHAR(20) NOT NULL,
    freeze_source VARCHAR(20) NULL,
    occurred_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_event_product_time (product_id, occurred_at, id),
    KEY idx_event_attempt (trade_attempt_id),
    CONSTRAINT fk_event_product FOREIGN KEY (product_id) REFERENCES product (id),
    CONSTRAINT fk_event_attempt FOREIGN KEY (trade_attempt_id) REFERENCES trade_attempt (id),
    CONSTRAINT chk_event_type CHECK (event_type IN
        ('PUBLISHED', 'MANUAL_FREEZE', 'MANUAL_UNFREEZE', 'MANUAL_OFFLINE', 'MANUAL_ONLINE',
         'INVENTORY_OFFLINE', 'TRADE_STARTED', 'TRADE_FAILED', 'TRADE_SUCCEEDED', 'AUCTION_UNSOLD')),
    CONSTRAINT chk_event_publish CHECK (event_type <> 'PUBLISHED' OR from_status IS NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Auction mode (PB-A01～A04). One session per AUCTION product; the winner is fulfilled
-- through an ordinary IN_TRANSACTION purchase_intent and the existing SUCCESS/FAILED flow.
CREATE TABLE auction_session (
    id BIGINT NOT NULL AUTO_INCREMENT,
    product_id BIGINT NOT NULL,
    start_price DECIMAL(10,2) NOT NULL,
    min_increment DECIMAL(10,2) NOT NULL,
    current_price DECIMAL(10,2) NULL,
    leader_customer_id BIGINT NULL,
    bid_count INT NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL,
    starts_at DATETIME(6) NOT NULL,
    ends_at DATETIME(6) NOT NULL,
    settled_at DATETIME(6) NULL,
    winner_intent_id BIGINT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_auction_product (product_id),
    UNIQUE KEY uk_auction_winner_intent (winner_intent_id),
    KEY idx_auction_status_ends (status, ends_at, id),
    KEY idx_auction_leader (leader_customer_id),
    CONSTRAINT fk_auction_product FOREIGN KEY (product_id) REFERENCES product (id),
    CONSTRAINT fk_auction_leader FOREIGN KEY (leader_customer_id) REFERENCES customer (id),
    CONSTRAINT fk_auction_winner_intent FOREIGN KEY (winner_intent_id) REFERENCES purchase_intent (id),
    CONSTRAINT chk_auction_prices CHECK (start_price > 0 AND min_increment > 0),
    CONSTRAINT chk_auction_window CHECK (ends_at > starts_at),
    CONSTRAINT chk_auction_status CHECK (status IN ('LIVE', 'ENDED_SOLD', 'ENDED_UNSOLD')),
    CONSTRAINT chk_auction_leading CHECK (
        (bid_count = 0 AND current_price IS NULL AND leader_customer_id IS NULL) OR
        (bid_count > 0 AND current_price IS NOT NULL AND current_price >= start_price AND
         leader_customer_id IS NOT NULL)),
    CONSTRAINT chk_auction_settlement CHECK (
        (status = 'LIVE' AND settled_at IS NULL AND winner_intent_id IS NULL) OR
        (status = 'ENDED_SOLD' AND settled_at IS NOT NULL AND bid_count > 0 AND winner_intent_id IS NOT NULL) OR
        (status = 'ENDED_UNSOLD' AND settled_at IS NOT NULL AND bid_count = 0 AND winner_intent_id IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Only accepted bids are stored. bid_seq equals the session bid_count after acceptance.
CREATE TABLE auction_bid (
    id BIGINT NOT NULL AUTO_INCREMENT,
    auction_id BIGINT NOT NULL,
    bid_seq INT NOT NULL,
    customer_id BIGINT NOT NULL,
    amount DECIMAL(10,2) NOT NULL,
    bid_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bid_auction_seq (auction_id, bid_seq),
    UNIQUE KEY uk_bid_auction_amount (auction_id, amount),
    KEY idx_bid_customer_time (customer_id, bid_at, id),
    CONSTRAINT fk_bid_auction FOREIGN KEY (auction_id) REFERENCES auction_session (id),
    CONSTRAINT fk_bid_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT chk_bid_seq CHECK (bid_seq > 0),
    CONSTRAINT chk_bid_amount CHECK (amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- In-app settlement reminders. The type fixes the recipient, so (auction, type) is the idempotency key.
CREATE TABLE auction_notification (
    id BIGINT NOT NULL AUTO_INCREMENT,
    auction_id BIGINT NOT NULL,
    notification_type VARCHAR(30) NOT NULL,
    recipient_role VARCHAR(10) NOT NULL,
    recipient_customer_id BIGINT NULL,
    product_name_snapshot VARCHAR(200) NOT NULL,
    final_price DECIMAL(10,2) NULL,
    created_at DATETIME(6) NOT NULL,
    read_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_notification_auction_type (auction_id, notification_type),
    KEY idx_notification_customer_time (recipient_customer_id, created_at, id),
    KEY idx_notification_role_time (recipient_role, created_at, id),
    CONSTRAINT fk_notification_auction FOREIGN KEY (auction_id) REFERENCES auction_session (id),
    CONSTRAINT fk_notification_customer FOREIGN KEY (recipient_customer_id) REFERENCES customer (id),
    CONSTRAINT chk_notification_type CHECK (notification_type IN ('AUCTION_SOLD', 'AUCTION_UNSOLD', 'AUCTION_WON')),
    CONSTRAINT chk_notification_recipient CHECK (
        (recipient_role = 'SELLER' AND recipient_customer_id IS NULL AND
         notification_type IN ('AUCTION_SOLD', 'AUCTION_UNSOLD')) OR
        (recipient_role = 'CUSTOMER' AND recipient_customer_id IS NOT NULL AND notification_type = 'AUCTION_WON')),
    CONSTRAINT chk_notification_price CHECK (
        (notification_type = 'AUCTION_UNSOLD' AND final_price IS NULL) OR
        (notification_type <> 'AUCTION_UNSOLD' AND final_price IS NOT NULL AND final_price > 0)),
    CONSTRAINT chk_notification_read CHECK (read_at IS NULL OR read_at >= created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- B-001: order header and immutable item snapshots. Fixed-price orders never use purchase_intent.
CREATE TABLE shop_order (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_no CHAR(36) NOT NULL,
    customer_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    total_amount LONGTEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    cancelled_by VARCHAR(20) NULL,
    cancelled_at DATETIME(6) NULL,
    cancel_reason VARCHAR(500) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    -- Challenge C (V9). Rows that existed before V9 are contract_version 'B' (history); new orders default to 'C'.
    contract_version CHAR(1) NOT NULL DEFAULT 'C',
    paid_at DATETIME(6) NULL,
    active_payment_attempt_id BIGINT NULL,
    delivery_recipient LONGTEXT NULL,
    delivery_phone LONGTEXT NULL,
    delivery_region LONGTEXT NULL,
    delivery_detail LONGTEXT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_shop_order_no (order_no),
    KEY idx_shop_order_customer_time (customer_id, created_at, id),
    KEY idx_shop_order_time (created_at, id),
    KEY idx_shop_order_status_time (status, created_at, id),
    CONSTRAINT fk_shop_order_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT chk_shop_order_no CHECK (order_no REGEXP
        '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'),
    CONSTRAINT chk_shop_order_status CHECK (status IN
          ('PLACED', 'PENDING_PAYMENT', 'PAID', 'CONFIRMED', 'PREPARED', 'SHIPPED', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT chk_shop_order_total CHECK (
        total_amount NOT REGEXP '[^0-9.]' AND total_amount REGEXP '^[0-9]+[.][0-9]{2}$' AND
        (total_amount NOT LIKE '0%' OR total_amount LIKE '0.%')),
    CONSTRAINT chk_shop_order_contract CHECK (
          contract_version IN ('A', 'B', 'C') AND
          (contract_version <> 'B' OR status IN ('PLACED', 'CONFIRMED', 'PREPARED', 'SHIPPED', 'COMPLETED', 'CANCELLED'))),
    CONSTRAINT chk_shop_order_delivery CHECK (
          (contract_version IN ('A', 'C') AND
           delivery_recipient IS NOT NULL AND CHAR_LENGTH(TRIM(delivery_recipient)) > 0 AND
           delivery_phone IS NOT NULL AND CHAR_LENGTH(TRIM(delivery_phone)) > 0 AND
           delivery_detail IS NOT NULL AND CHAR_LENGTH(TRIM(delivery_detail)) > 0 AND
           (delivery_region IS NULL OR CHAR_LENGTH(TRIM(delivery_region)) > 0)) OR
          (contract_version = 'B' AND delivery_recipient IS NULL AND delivery_phone IS NULL AND
           delivery_region IS NULL AND delivery_detail IS NULL) OR
          (contract_version = 'A' AND status NOT IN ('SHIPPED', 'COMPLETED') AND delivery_recipient IS NULL AND
           delivery_phone IS NULL AND delivery_region IS NULL AND delivery_detail IS NULL)),
    CONSTRAINT chk_shop_order_paid CHECK (
          (contract_version = 'B' AND paid_at IS NULL AND active_payment_attempt_id IS NULL) OR
          (contract_version IN ('A', 'C') AND
           ((status IN ('PLACED', 'PENDING_PAYMENT') AND paid_at IS NULL) OR
            (status IN ('PAID', 'CONFIRMED', 'PREPARED', 'SHIPPED', 'COMPLETED') AND paid_at IS NOT NULL) OR
            status = 'CANCELLED') AND
           (paid_at IS NULL OR (paid_at >= created_at AND paid_at < created_at + INTERVAL 24 HOUR)))),
    CONSTRAINT chk_shop_order_cancel CHECK (
          (status = 'CANCELLED' AND cancelled_by IS NOT NULL AND cancelled_by IN ('CUSTOMER', 'SELLER', 'SYSTEM') AND
           cancelled_at IS NOT NULL AND cancelled_at >= created_at AND
           (cancelled_by <> 'SYSTEM' OR
            (contract_version IN ('A', 'C') AND paid_at IS NULL AND cancelled_at >= created_at + INTERVAL 24 HOUR))) OR
          (status <> 'CANCELLED' AND cancelled_by IS NULL AND cancelled_at IS NULL AND cancel_reason IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE order_item (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    product_name_snapshot VARCHAR(200) NOT NULL,
    unit_price_snapshot DECIMAL(10,2) NOT NULL,
    quantity_snapshot LONGTEXT NOT NULL,
    line_amount_snapshot LONGTEXT NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_item_product (order_id, product_id),
    KEY idx_order_item_product (product_id),
    CONSTRAINT fk_order_item_order FOREIGN KEY (order_id) REFERENCES shop_order (id),
    CONSTRAINT fk_order_item_product FOREIGN KEY (product_id) REFERENCES product (id),
    CONSTRAINT chk_order_item_price CHECK (unit_price_snapshot > 0),
    CONSTRAINT chk_order_item_quantity CHECK (
        quantity_snapshot <> '' AND quantity_snapshot NOT REGEXP '[^0-9]' AND quantity_snapshot NOT LIKE '0%'),
    CONSTRAINT chk_order_item_amount CHECK (
        line_amount_snapshot NOT REGEXP '[^0-9.]' AND line_amount_snapshot REGEXP '^[0-9]+[.][0-9]{2}$' AND
        (line_amount_snapshot NOT LIKE '0%' OR line_amount_snapshot LIKE '0.%'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Order snapshot immutability; the order guard trigger is created last (it reads payment_attempt).
DELIMITER //
CREATE TRIGGER trg_order_item_immutable BEFORE UPDATE ON order_item
FOR EACH ROW
BEGIN
  IF NEW.order_id <> OLD.order_id OR NEW.product_id <> OLD.product_id
     OR NEW.product_name_snapshot <> OLD.product_name_snapshot
     OR NEW.unit_price_snapshot <> OLD.unit_price_snapshot
     OR NEW.quantity_snapshot <> OLD.quantity_snapshot
     OR NEW.line_amount_snapshot <> OLD.line_amount_snapshot THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'order item snapshots are immutable';
  END IF;
END//
DELIMITER ;

-- B-002: server-side favorites and cart. One row per (customer, product); cart rows are removed by
-- DELETE (never by quantity 0) and a removed row id is remembered in cart_item_tombstone.
CREATE TABLE favorite (
    id BIGINT NOT NULL AUTO_INCREMENT,
    customer_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_favorite_customer_product (customer_id, product_id),
    KEY idx_favorite_customer_time (customer_id, created_at, id),
    KEY idx_favorite_product (product_id),
    CONSTRAINT fk_favorite_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT fk_favorite_product FOREIGN KEY (product_id) REFERENCES product (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Per-customer/product operation counters, maintained under the customer lock. A move-to-favorites
-- receipt stores the sequence it produced, so a later independent cancel is detected by
-- last_cancel_seq > stored sequence rather than by guessing from whether the favorite exists.
CREATE TABLE favorite_mutation (
    customer_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    operation_seq BIGINT NOT NULL DEFAULT 0,
    last_cancel_seq BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (customer_id, product_id),
    KEY idx_favorite_mutation_product (product_id),
    CONSTRAINT fk_favorite_mutation_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT fk_favorite_mutation_product FOREIGN KEY (product_id) REFERENCES product (id),
    CONSTRAINT chk_favorite_mutation_seq CHECK (last_cancel_seq >= 0 AND operation_seq >= last_cancel_seq)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE cart_item (
    id BIGINT NOT NULL AUTO_INCREMENT,
    customer_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    quantity LONGTEXT NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cart_customer_product (customer_id, product_id),
    KEY idx_cart_customer (customer_id, id),
    KEY idx_cart_product (product_id),
    CONSTRAINT fk_cart_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT fk_cart_product FOREIGN KEY (product_id) REFERENCES product (id),
    CONSTRAINT chk_cart_quantity CHECK (
        quantity <> '' AND quantity NOT REGEXP '[^0-9]' AND quantity NOT LIKE '0%')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Written in the same transaction as every cart row removal (delete, clear, move, checkout remainder 0).
-- No foreign key on cart_item_id: the row is gone. AUTO_INCREMENT is persistent in MySQL 8, so ids are
-- never reused and a stale cartItemId can be told apart from an unknown one.
CREATE TABLE cart_item_tombstone (
    id BIGINT NOT NULL AUTO_INCREMENT,
    cart_item_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    removed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cart_tombstone_item (cart_item_id),
    KEY idx_cart_tombstone_customer (customer_id, cart_item_id),
    CONSTRAINT fk_cart_tombstone_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT fk_cart_tombstone_product FOREIGN KEY (product_id) REFERENCES product (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- B-003: checkout confirmation snapshot (no order, no stock change) and idempotency receipts.
CREATE TABLE checkout_confirmation (
    id BIGINT NOT NULL AUTO_INCREMENT,
    token CHAR(36) NOT NULL,
    customer_id BIGINT NOT NULL,
    total_amount LONGTEXT NOT NULL,
    digest CHAR(64) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    -- V9: set in the order-creating transaction; a consumed token never creates a second order.
    consumed_at DATETIME(6) NULL,
    consumed_order_id BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_confirmation_token (token),
    UNIQUE KEY uk_confirmation_consumed_order (consumed_order_id),
    KEY idx_confirmation_customer_time (customer_id, created_at, id),
    CONSTRAINT fk_confirmation_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT fk_confirmation_consumed_order FOREIGN KEY (consumed_order_id) REFERENCES shop_order (id),
    CONSTRAINT chk_confirmation_consumed CHECK (
        (consumed_at IS NULL AND consumed_order_id IS NULL) OR (consumed_at IS NOT NULL AND consumed_order_id IS NOT NULL)),
    CONSTRAINT chk_confirmation_total CHECK (
        total_amount NOT REGEXP '[^0-9.]' AND total_amount REGEXP '^[0-9]+[.][0-9]{2}$' AND
        (total_amount NOT LIKE '0%' OR total_amount LIKE '0.%'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE checkout_confirmation_item (
    id BIGINT NOT NULL AUTO_INCREMENT,
    confirmation_id BIGINT NOT NULL,
    cart_item_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    unit_price DECIMAL(10,2) NOT NULL,
    quantity LONGTEXT NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_confirmation_item_cart (confirmation_id, cart_item_id),
    KEY idx_confirmation_item_product (product_id),
    CONSTRAINT fk_confirmation_item_confirmation FOREIGN KEY (confirmation_id) REFERENCES checkout_confirmation (id),
    CONSTRAINT fk_confirmation_item_product FOREIGN KEY (product_id) REFERENCES product (id),
    CONSTRAINT chk_confirmation_item_price CHECK (unit_price > 0),
    CONSTRAINT chk_confirmation_item_quantity CHECK (
        quantity <> '' AND quantity NOT REGEXP '[^0-9]' AND quantity NOT LIKE '0%')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Only successful results are stored, in the same transaction as the business change; no JWT or password.
CREATE TABLE operation_receipt (
    id BIGINT NOT NULL AUTO_INCREMENT,
    customer_id BIGINT NOT NULL,
    operation_type VARCHAR(30) NOT NULL,
    request_key CHAR(36) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    result_payload LONGTEXT NOT NULL,
    completed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_receipt_request (customer_id, operation_type, request_key),
    CONSTRAINT fk_receipt_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT chk_receipt_type CHECK (operation_type IN ('CART_ADD', 'CHECKOUT', 'MOVE_TO_FAVORITES', 'AFTER_SALE_SUBMIT')),
    CONSTRAINT chk_receipt_payload CHECK (JSON_VALID(result_payload))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ======================= Challenge C (V9) =======================

-- C-002: address book. At most one default per customer (generated column + unique key); order delivery
-- addresses are copied into shop_order and never reference this table, so deleting an address changes no order.
-- Text columns are LONGTEXT (no 64 KB cap): no length, phone-format or count limit is a business rule (C-000 §3).
CREATE TABLE customer_address (
    id BIGINT NOT NULL AUTO_INCREMENT,
    customer_id BIGINT NOT NULL,
    recipient LONGTEXT NOT NULL,
    phone LONGTEXT NOT NULL,
    region LONGTEXT NULL,
    detail LONGTEXT NOT NULL,
    is_default TINYINT(1) NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    default_customer_id BIGINT GENERATED ALWAYS AS (CASE WHEN is_default = 1 THEN customer_id ELSE NULL END) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uk_address_default (default_customer_id),
    KEY idx_address_customer (customer_id, id),
    CONSTRAINT fk_address_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT chk_address_default CHECK (is_default IN (0, 1)),
    CONSTRAINT chk_address_text CHECK (
        CHAR_LENGTH(TRIM(recipient)) > 0 AND CHAR_LENGTH(TRIM(phone)) > 0 AND CHAR_LENGTH(TRIM(detail)) > 0 AND
        (region IS NULL OR CHAR_LENGTH(TRIM(region)) > 0)),
    CONSTRAINT chk_address_time CHECK (updated_at >= created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- C-001: payment attempts. One PROCESSING attempt per order (generated column + unique key); a request key is
-- unique per order and the stored hash tells a transport retry from a different body (code 41013).
CREATE TABLE payment_attempt (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    method VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    request_key CHAR(36) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    provider_result VARCHAR(20) NULL,
    provider_result_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    finished_at DATETIME(6) NULL,
    processing_order_id BIGINT GENERATED ALWAYS AS (CASE WHEN status = 'PROCESSING' THEN order_id ELSE NULL END) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uk_payment_attempt_request (order_id, request_key),
    UNIQUE KEY uk_payment_attempt_processing (processing_order_id),
    KEY idx_payment_attempt_order (order_id, id),
    CONSTRAINT fk_payment_attempt_order FOREIGN KEY (order_id) REFERENCES shop_order (id),
    CONSTRAINT chk_payment_attempt_method CHECK (method IN ('BANK_CARD', 'CREDIT_CARD', 'ALIPAY', 'WECHAT')),
    CONSTRAINT chk_payment_attempt_status CHECK (status IN ('PROCESSING', 'SUCCEEDED', 'FAILED', 'VOIDED')),
    CONSTRAINT chk_payment_attempt_finish CHECK (
        (status = 'PROCESSING' AND finished_at IS NULL) OR
        (status <> 'PROCESSING' AND finished_at IS NOT NULL AND finished_at >= created_at)),
    CONSTRAINT chk_payment_attempt_provider CHECK (
        (provider_result IS NULL AND provider_result_at IS NULL) OR
        (provider_result IS NOT NULL AND provider_result IN ('SUCCESS', 'FAILURE', 'ABANDON') AND provider_result_at IS NOT NULL)),
    CONSTRAINT chk_payment_attempt_success CHECK (status <> 'SUCCEEDED' OR (provider_result IS NOT NULL AND provider_result = 'SUCCESS')),
    CONSTRAINT chk_payment_attempt_request CHECK (
        request_hash REGEXP '^[0-9a-fA-F]{64}$' AND
        request_key REGEXP '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Only now can shop_order point at an attempt (the attempt table references the order).
ALTER TABLE shop_order ADD CONSTRAINT fk_shop_order_active_attempt
    FOREIGN KEY (active_payment_attempt_id) REFERENCES payment_attempt (id);

-- C-000 §5.3: provider events are persisted before the order accepts them, so a lost response or a restart
-- can be replayed (processed_at NULL = not yet confirmed locally). The event key makes replays idempotent.
CREATE TABLE payment_provider_event (
    id BIGINT NOT NULL AUTO_INCREMENT,
    attempt_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    event_key CHAR(36) NOT NULL,
    outcome VARCHAR(20) NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    processed_at DATETIME(6) NULL,
    process_result VARCHAR(20) NULL,
    ignore_reason VARCHAR(40) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_provider_event_key (attempt_id, event_key),
    KEY idx_provider_event_pending (processed_at, id),
    KEY idx_provider_event_order (order_id, id),
    CONSTRAINT fk_provider_event_attempt FOREIGN KEY (attempt_id) REFERENCES payment_attempt (id),
    CONSTRAINT fk_provider_event_order FOREIGN KEY (order_id) REFERENCES shop_order (id),
    CONSTRAINT chk_provider_event_outcome CHECK (outcome IN ('SUCCESS', 'FAILURE', 'ABANDON')),
    CONSTRAINT chk_provider_event_processed CHECK (
        (processed_at IS NULL AND process_result IS NULL AND ignore_reason IS NULL) OR
        (processed_at IS NOT NULL AND processed_at >= occurred_at AND
         ((process_result IS NOT NULL AND process_result = 'APPLIED' AND ignore_reason IS NULL) OR
          (process_result IS NOT NULL AND process_result = 'IGNORED' AND ignore_reason IS NOT NULL))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- A success accepted by the local order transaction. order_id and attempt_id are each unique: an order is paid
-- at most once and an attempt succeeds at most once. Immutable once written (trigger below).
CREATE TABLE payment_success (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    attempt_id BIGINT NOT NULL,
    method VARCHAR(20) NOT NULL,
    amount LONGTEXT NOT NULL,
    paid_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_payment_success_order (order_id),
    UNIQUE KEY uk_payment_success_attempt (attempt_id),
    CONSTRAINT fk_payment_success_order FOREIGN KEY (order_id) REFERENCES shop_order (id),
    CONSTRAINT fk_payment_success_attempt FOREIGN KEY (attempt_id) REFERENCES payment_attempt (id),
    CONSTRAINT chk_payment_success_method CHECK (method IN ('BANK_CARD', 'CREDIT_CARD', 'ALIPAY', 'WECHAT')),
    CONSTRAINT chk_payment_success_amount CHECK (
        amount NOT REGEXP '[^0-9.]' AND amount REGEXP '^[0-9]+[.][0-9]{2}$' AND
        (amount NOT LIKE '0%' OR amount LIKE '0.%') AND amount <> '0.00')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Refunds are bookkeeping only (no real fund channel). (source_type, source_id) is unique: one refund per
-- cancellation and one per after-sale application. For a cancellation source_id is the order id.
CREATE TABLE refund_record (
    id BIGINT NOT NULL AUTO_INCREMENT,
    source_type VARCHAR(20) NOT NULL,
    source_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    amount LONGTEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'REFUNDED',
    refunded_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refund_source (source_type, source_id),
    KEY idx_refund_order (order_id, id),
    CONSTRAINT fk_refund_order FOREIGN KEY (order_id) REFERENCES shop_order (id),
    CONSTRAINT chk_refund_source CHECK (source_type IN ('CANCELLATION', 'AFTER_SALE')),
    CONSTRAINT chk_refund_cancellation CHECK (source_type <> 'CANCELLATION' OR source_id = order_id),
    CONSTRAINT chk_refund_status CHECK (status = 'REFUNDED'),
    CONSTRAINT chk_refund_amount CHECK (
        amount NOT REGEXP '[^0-9.]' AND amount REGEXP '^[0-9]+[.][0-9]{2}$' AND
        (amount NOT LIKE '0%' OR amount LIKE '0.%') AND amount <> '0.00')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- C-001: carrier dictionary (merchants pick a code; the name is never typed) and the per-order logistics row.
CREATE TABLE logistics_carrier (
    code VARCHAR(20) NOT NULL,
    name VARCHAR(50) NOT NULL,
    sort_order INT NOT NULL,
    PRIMARY KEY (code),
    UNIQUE KEY uk_logistics_carrier_name (name),
    CONSTRAINT chk_logistics_carrier_code CHECK (code REGEXP '^[A-Z0-9_]+$')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT IGNORE INTO logistics_carrier (code, name, sort_order) VALUES
    ('SF', '顺丰', 10), ('ZTO', '中通', 20), ('YTO', '圆通', 30), ('STO', '申通', 40), ('YD', '韵达', 50);

-- One row per order (order_id unique); status null = "暂无物流跟踪信息". A tracking number is overwritten, not
-- versioned. exception_message carries the fixed delivery-exception hint; it is not an order or logistics state.
CREATE TABLE order_logistics (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    carrier_code VARCHAR(20) NOT NULL,
    tracking_no VARCHAR(255) NOT NULL,
    status VARCHAR(20) NULL,
    status_time DATETIME(6) NULL,
    exception_message VARCHAR(255) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_logistics_order (order_id),
    KEY idx_order_logistics_progress (status, status_time, id),
    CONSTRAINT fk_order_logistics_order FOREIGN KEY (order_id) REFERENCES shop_order (id),
    CONSTRAINT fk_order_logistics_carrier FOREIGN KEY (carrier_code) REFERENCES logistics_carrier (code),
    CONSTRAINT chk_order_logistics_tracking CHECK (CHAR_LENGTH(TRIM(tracking_no)) > 0),
    CONSTRAINT chk_order_logistics_status CHECK (
        (status IS NULL AND status_time IS NULL) OR
        (status IS NOT NULL AND status IN ('COLLECTED', 'IN_TRANSIT', 'OUT_FOR_DELIVERY', 'DELIVERED') AND status_time IS NOT NULL)),
    CONSTRAINT chk_order_logistics_exception CHECK (exception_message IS NULL OR CHAR_LENGTH(TRIM(exception_message)) > 0),
    CONSTRAINT chk_order_logistics_time CHECK (updated_at >= created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- C-003: after-sale application. order_item_id is unique and the row is never deleted (trigger), so an item
-- can be applied for exactly once for life. The result is registered once (trigger). Money comes from the order
-- item snapshot; refunds live in refund_record. No order state is added.
CREATE TABLE after_sale_application (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_item_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    quantity LONGTEXT NOT NULL,
    title LONGTEXT NOT NULL,
    description LONGTEXT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    submitted_at DATETIME(6) NOT NULL,
    result VARCHAR(20) NULL,
    processed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_after_sale_item (order_item_id),
    KEY idx_after_sale_order (order_id, id),
    KEY idx_after_sale_customer_time (customer_id, submitted_at, id),
    KEY idx_after_sale_time (submitted_at, id),
    CONSTRAINT fk_after_sale_item FOREIGN KEY (order_item_id) REFERENCES order_item (id),
    CONSTRAINT fk_after_sale_order FOREIGN KEY (order_id) REFERENCES shop_order (id),
    CONSTRAINT fk_after_sale_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT chk_after_sale_quantity CHECK (
        quantity <> '' AND quantity NOT REGEXP '[^0-9]' AND quantity NOT LIKE '0%'),
    CONSTRAINT chk_after_sale_title CHECK (CHAR_LENGTH(TRIM(title)) > 0),
    CONSTRAINT chk_after_sale_description CHECK (description IS NULL OR CHAR_LENGTH(TRIM(description)) > 0),
    CONSTRAINT chk_after_sale_status CHECK (
        (status = 'PENDING' AND result IS NULL AND processed_at IS NULL) OR
        (status = 'PROCESSED' AND result IS NOT NULL AND result IN ('RETURN', 'REFUND', 'RETURN_REFUND', 'EXCHANGE') AND
         processed_at IS NOT NULL AND processed_at >= submitted_at))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Uploaded after-sale files. application_id stays NULL until the submission binds the file (an unbound row is
-- upload staging, not a draft). The storage key is chosen by the server; there is no count, format or size cap.
CREATE TABLE after_sale_attachment (
    id BIGINT NOT NULL AUTO_INCREMENT,
    uploader_customer_id BIGINT NOT NULL,
    application_id BIGINT NULL,
    storage_key VARCHAR(100) NOT NULL,
    original_name LONGTEXT NOT NULL,
    content_type VARCHAR(255) NULL,
    size_bytes BIGINT NULL,
    uploaded_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_after_sale_attachment_key (storage_key),
    KEY idx_after_sale_attachment_application (application_id, id),
    KEY idx_after_sale_attachment_orphan (application_id, uploaded_at, id),
    KEY idx_after_sale_attachment_uploader (uploader_customer_id, id),
    CONSTRAINT fk_after_sale_attachment_customer FOREIGN KEY (uploader_customer_id) REFERENCES customer (id),
    CONSTRAINT fk_after_sale_attachment_application FOREIGN KEY (application_id) REFERENCES after_sale_application (id),
    CONSTRAINT chk_after_sale_attachment_key CHECK (CHAR_LENGTH(storage_key) > 0 AND storage_key NOT REGEXP '[/\\\\]'),
    CONSTRAINT chk_after_sale_attachment_name CHECK (CHAR_LENGTH(TRIM(original_name)) > 0),
    CONSTRAINT chk_after_sale_attachment_size CHECK (size_bytes IS NULL OR size_bytes >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ---------------------------------------------------------------------------------------------------------
-- Triggers.
-- ---------------------------------------------------------------------------------------------------------
DELIMITER //

-- Identity, money, contract, delivery address and payment time never change once set; a terminal order keeps
-- its state, cancellation record, payment time and active attempt. Logistics and after-sale results live in
-- their own tables, so a terminal order does not block them.
CREATE TRIGGER trg_shop_order_guard BEFORE UPDATE ON shop_order
FOR EACH ROW
BEGIN
  IF NEW.order_no <> OLD.order_no OR NEW.customer_id <> OLD.customer_id
     OR NEW.total_amount <> OLD.total_amount OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'order identity, owner, total and creation time are immutable';
  END IF;
  IF NEW.contract_version <> OLD.contract_version THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'order contract version and delivery address are immutable';
  END IF;
  -- The delivery address never changes, with one exception (V12): an Agent order created without an address may be
  -- given one, once, until it ships or ends. chk_shop_order_delivery then requires the new address to be complete.
  IF (NOT (NEW.delivery_recipient <=> OLD.delivery_recipient) OR NOT (NEW.delivery_phone <=> OLD.delivery_phone)
      OR NOT (NEW.delivery_region <=> OLD.delivery_region) OR NOT (NEW.delivery_detail <=> OLD.delivery_detail))
     AND NOT (OLD.contract_version = 'A' AND OLD.delivery_recipient IS NULL AND OLD.delivery_phone IS NULL
              AND OLD.delivery_region IS NULL AND OLD.delivery_detail IS NULL
              AND OLD.status NOT IN ('SHIPPED', 'COMPLETED', 'CANCELLED')) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'order contract version and delivery address are immutable';
  END IF;
  IF OLD.paid_at IS NOT NULL AND NOT (NEW.paid_at <=> OLD.paid_at) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'payment time cannot change once set';
  END IF;
  IF OLD.paid_at IS NOT NULL AND NOT (NEW.active_payment_attempt_id <=> OLD.active_payment_attempt_id) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'active payment attempt cannot change after payment';
  END IF;
  IF OLD.status IN ('COMPLETED', 'CANCELLED') AND
     (NEW.status <> OLD.status OR NOT (NEW.cancelled_by <=> OLD.cancelled_by)
      OR NOT (NEW.cancelled_at <=> OLD.cancelled_at) OR NOT (NEW.cancel_reason <=> OLD.cancel_reason)
      OR NOT (NEW.paid_at <=> OLD.paid_at)
      OR NOT (NEW.active_payment_attempt_id <=> OLD.active_payment_attempt_id)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'terminal orders cannot change';
  END IF;
  IF NEW.active_payment_attempt_id IS NOT NULL AND NOT (NEW.active_payment_attempt_id <=> OLD.active_payment_attempt_id)
     AND NOT EXISTS (SELECT 1 FROM payment_attempt WHERE id = NEW.active_payment_attempt_id AND order_id = NEW.id) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'active payment attempt must belong to the order';
  END IF;
END//

CREATE TRIGGER trg_customer_address_guard BEFORE UPDATE ON customer_address
FOR EACH ROW
BEGIN
  IF NEW.customer_id <> OLD.customer_id OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'address owner and creation time are immutable';
  END IF;
END//

-- Attempt identity never changes; a finished attempt stays finished; the provider result is recorded once.
CREATE TRIGGER trg_payment_attempt_guard BEFORE UPDATE ON payment_attempt
FOR EACH ROW
BEGIN
  IF NEW.order_id <> OLD.order_id OR NEW.method <> OLD.method OR NEW.request_key <> OLD.request_key
     OR NEW.request_hash <> OLD.request_hash OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'payment attempt identity is immutable';
  END IF;
  IF OLD.status <> 'PROCESSING' AND (NEW.status <> OLD.status OR NOT (NEW.finished_at <=> OLD.finished_at)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'finished payment attempts cannot change';
  END IF;
  IF OLD.provider_result IS NOT NULL AND
     (NOT (NEW.provider_result <=> OLD.provider_result) OR NOT (NEW.provider_result_at <=> OLD.provider_result_at)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'provider result is recorded once';
  END IF;
END//

CREATE TRIGGER trg_payment_provider_event_guard BEFORE UPDATE ON payment_provider_event
FOR EACH ROW
BEGIN
  IF NEW.attempt_id <> OLD.attempt_id OR NEW.order_id <> OLD.order_id OR NEW.event_key <> OLD.event_key
     OR NEW.outcome <> OLD.outcome OR NEW.occurred_at <> OLD.occurred_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'provider event content is immutable';
  END IF;
  IF OLD.processed_at IS NOT NULL AND
     (NOT (NEW.processed_at <=> OLD.processed_at) OR NOT (NEW.process_result <=> OLD.process_result)
      OR NOT (NEW.ignore_reason <=> OLD.ignore_reason)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'provider event is processed once';
  END IF;
END//

-- A success must name an attempt of the same order and method, carry exactly the order total, and fall inside
-- the 24h window; all compared values are immutable on their own rows. Written once, never changed or removed.
CREATE TRIGGER trg_payment_success_insert BEFORE INSERT ON payment_success
FOR EACH ROW
BEGIN
  DECLARE o_total LONGTEXT;
  DECLARE o_created DATETIME(6);
  DECLARE o_contract CHAR(1);
  DECLARE a_order BIGINT;
  DECLARE a_method VARCHAR(20);
  SELECT total_amount, created_at, contract_version INTO o_total, o_created, o_contract
    FROM shop_order WHERE id = NEW.order_id;
  SELECT order_id, method INTO a_order, a_method FROM payment_attempt WHERE id = NEW.attempt_id;
  IF o_contract IS NULL OR o_contract NOT IN ('A', 'C') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'payments exist only for challenge-C and Agent orders';
  END IF;
  IF a_order IS NULL OR a_order <> NEW.order_id OR a_method <> NEW.method THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'payment success must match its attempt order and method';
  END IF;
  IF NEW.amount <> o_total THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'payment amount must equal the order total';
  END IF;
  IF NEW.paid_at < o_created OR NEW.paid_at >= o_created + INTERVAL 24 HOUR THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'payment must be accepted within 24 hours of order creation';
  END IF;
END//
CREATE TRIGGER trg_payment_success_update BEFORE UPDATE ON payment_success
FOR EACH ROW
BEGIN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'payment success records are immutable';
END//
CREATE TRIGGER trg_payment_success_delete BEFORE DELETE ON payment_success
FOR EACH ROW
BEGIN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'payment success records cannot be deleted';
END//

-- A cancellation refund equals the order total; an after-sale refund names an application of the same order.
CREATE TRIGGER trg_refund_record_insert BEFORE INSERT ON refund_record
FOR EACH ROW
BEGIN
  DECLARE o_total LONGTEXT;
  DECLARE o_contract CHAR(1);
  DECLARE s_order BIGINT;
  SELECT total_amount, contract_version INTO o_total, o_contract FROM shop_order WHERE id = NEW.order_id;
  IF o_contract IS NULL OR o_contract NOT IN ('A', 'C') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'refunds exist only for challenge-C and Agent orders';
  END IF;
  IF NEW.source_type = 'CANCELLATION' AND NEW.amount <> o_total THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a cancellation refund must equal the order total';
  END IF;
  IF NEW.source_type = 'AFTER_SALE' THEN
    SELECT order_id INTO s_order FROM after_sale_application WHERE id = NEW.source_id;
    IF s_order IS NULL OR s_order <> NEW.order_id THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an after-sale refund must reference an application of the same order';
    END IF;
  END IF;
END//
CREATE TRIGGER trg_refund_record_update BEFORE UPDATE ON refund_record
FOR EACH ROW
BEGIN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'refund records are immutable';
END//
CREATE TRIGGER trg_refund_record_delete BEFORE DELETE ON refund_record
FOR EACH ROW
BEGIN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'refund records cannot be deleted';
END//

-- Logistics progress only moves forward; the order and carrier link of a row is fixed apart from the tracking
-- number and carrier, which a merchant may correct.
CREATE TRIGGER trg_order_logistics_guard BEFORE UPDATE ON order_logistics
FOR EACH ROW
BEGIN
  IF NEW.order_id <> OLD.order_id OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'logistics order and creation time are immutable';
  END IF;
  IF OLD.status IS NOT NULL AND
     (NEW.status IS NULL OR
      FIELD(NEW.status, 'COLLECTED', 'IN_TRANSIT', 'OUT_FOR_DELIVERY', 'DELIVERED') <
      FIELD(OLD.status, 'COLLECTED', 'IN_TRANSIT', 'OUT_FOR_DELIVERY', 'DELIVERED')) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'logistics status cannot move backwards';
  END IF;
END//

-- Application insert: the item belongs to the order, the order belongs to the customer and is a challenge-C
-- order, and the quantity does not exceed the purchased quantity. Quantities are canonical decimal strings, so
-- "a <= b" is "shorter, or equal length and not greater" and holds for numbers of any size.
CREATE TRIGGER trg_after_sale_insert BEFORE INSERT ON after_sale_application
FOR EACH ROW
BEGIN
  DECLARE i_order BIGINT;
  DECLARE i_quantity LONGTEXT;
  DECLARE o_customer BIGINT;
  DECLARE o_contract CHAR(1);
  SELECT order_id, quantity_snapshot INTO i_order, i_quantity FROM order_item WHERE id = NEW.order_item_id;
  SELECT customer_id, contract_version INTO o_customer, o_contract FROM shop_order WHERE id = NEW.order_id;
  IF i_order IS NULL OR i_order <> NEW.order_id THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'after-sale item must belong to the order';
  END IF;
  IF o_customer IS NULL OR o_customer <> NEW.customer_id THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'after-sale applicant must own the order';
  END IF;
  IF o_contract IS NULL OR o_contract NOT IN ('A', 'C') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'after-sale applies to challenge-C and Agent orders only';
  END IF;
  IF NOT (CHAR_LENGTH(NEW.quantity) < CHAR_LENGTH(i_quantity) OR
          (CHAR_LENGTH(NEW.quantity) = CHAR_LENGTH(i_quantity) AND NEW.quantity <= i_quantity)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'after-sale quantity cannot exceed the purchased quantity';
  END IF;
END//
-- There is no edit, withdrawal or draft: content never changes, and the single result is final.
CREATE TRIGGER trg_after_sale_update BEFORE UPDATE ON after_sale_application
FOR EACH ROW
BEGIN
  IF NEW.order_item_id <> OLD.order_item_id OR NEW.order_id <> OLD.order_id OR NEW.customer_id <> OLD.customer_id
     OR NEW.quantity <> OLD.quantity OR NEW.title <> OLD.title OR NOT (NEW.description <=> OLD.description)
     OR NEW.submitted_at <> OLD.submitted_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'after-sale application content is immutable';
  END IF;
  IF OLD.status = 'PROCESSED' AND
     (NEW.status <> OLD.status OR NOT (NEW.result <=> OLD.result) OR NOT (NEW.processed_at <=> OLD.processed_at)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'after-sale result is registered once';
  END IF;
END//
CREATE TRIGGER trg_after_sale_delete BEFORE DELETE ON after_sale_application
FOR EACH ROW
BEGIN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'after-sale applications are kept for life';
END//

-- An attachment is bound once, by its own uploader; bound files are never removed, unbound ones may be cleaned.
CREATE TRIGGER trg_after_sale_attachment_update BEFORE UPDATE ON after_sale_attachment
FOR EACH ROW
BEGIN
  DECLARE a_customer BIGINT;
  IF NEW.uploader_customer_id <> OLD.uploader_customer_id OR NEW.storage_key <> OLD.storage_key
     OR NEW.original_name <> OLD.original_name OR NEW.uploaded_at <> OLD.uploaded_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'attachment identity is immutable';
  END IF;
  IF OLD.application_id IS NOT NULL AND NOT (NEW.application_id <=> OLD.application_id) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a bound attachment cannot be rebound';
  END IF;
  IF OLD.application_id IS NULL AND NEW.application_id IS NOT NULL THEN
    SELECT customer_id INTO a_customer FROM after_sale_application WHERE id = NEW.application_id;
    IF a_customer IS NULL OR a_customer <> NEW.uploader_customer_id THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'only the uploader can attach a file to an application';
    END IF;
  END IF;
END//
CREATE TRIGGER trg_after_sale_attachment_delete BEFORE DELETE ON after_sale_attachment
FOR EACH ROW
BEGIN
  IF OLD.application_id IS NOT NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'bound attachments cannot be deleted';
  END IF;
END//
DELIMITER ;

-- ======================= Agent+ idempotency and checkout sessions (V11, AG-015) =======================
-- agent_idempotency_record: one successful (2xx) response per (merchant, method, resource path, key); never edited,
-- kept until its retention time (24 h after the session ends, or after the write when there is no session).
-- agent_checkout_session: the authoritative session, immutable once COMPLETED/CANCELED and never deleted.
-- shop_order.checkout_session_id: unique, so one session creates at most one order. Contract version 'A' for Agent
-- orders is NOT part of this version (V9's order CHECKs and trg_shop_order_guard only know B and C).
CREATE TABLE agent_checkout_session (
    id BIGINT NOT NULL AUTO_INCREMENT,
    public_id VARCHAR(40) NOT NULL,
    merchant_id VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'IN_PROGRESS',
    currency CHAR(3) NOT NULL DEFAULT 'CNY',
    buyer_json LONGTEXT NOT NULL DEFAULT ('{}'),
    lines_json LONGTEXT NOT NULL,
    total_cents BIGINT NOT NULL,
    order_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    completed_at DATETIME(6) NULL,
    canceled_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_session_public (public_id),
    UNIQUE KEY uk_agent_session_order (order_id),
    KEY idx_agent_session_merchant (merchant_id, id),
    CONSTRAINT fk_agent_session_order FOREIGN KEY (order_id) REFERENCES shop_order (id),
    CONSTRAINT chk_agent_session_public CHECK (public_id REGEXP '^[A-Za-z0-9_-]{3,40}$'),
    CONSTRAINT chk_agent_session_merchant CHECK (CHAR_LENGTH(TRIM(merchant_id)) > 0),
    CONSTRAINT chk_agent_session_currency CHECK (currency = 'CNY'),
    CONSTRAINT chk_agent_session_buyer CHECK (JSON_VALID(buyer_json) AND JSON_TYPE(buyer_json) = 'OBJECT'),
    CONSTRAINT chk_agent_session_lines CHECK (
        JSON_VALID(lines_json) AND JSON_TYPE(lines_json) = 'ARRAY' AND JSON_LENGTH(lines_json) > 0),
    CONSTRAINT chk_agent_session_total CHECK (total_cents > 0),
    CONSTRAINT chk_agent_session_state CHECK (
        (status = 'IN_PROGRESS' AND order_id IS NULL AND completed_at IS NULL AND canceled_at IS NULL) OR
        (status = 'COMPLETED' AND order_id IS NOT NULL AND completed_at IS NOT NULL AND canceled_at IS NULL) OR
        (status = 'CANCELED' AND order_id IS NULL AND canceled_at IS NOT NULL AND completed_at IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE agent_idempotency_record (
    id BIGINT NOT NULL AUTO_INCREMENT,
    merchant_id VARCHAR(64) NOT NULL,
    http_method VARCHAR(7) NOT NULL,
    resource_path VARCHAR(255) NOT NULL,
    idempotency_key CHAR(36) NOT NULL,
    request_digest CHAR(64) NOT NULL,
    response_status SMALLINT NOT NULL,
    response_body LONGTEXT NOT NULL,
    checkout_session_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_idem_scope (merchant_id, http_method, resource_path, idempotency_key),
    KEY idx_agent_idem_session (checkout_session_id),
    KEY idx_agent_idem_expiry (expires_at),
    CONSTRAINT fk_agent_idem_session FOREIGN KEY (checkout_session_id) REFERENCES agent_checkout_session (id),
    CONSTRAINT chk_agent_idem_merchant CHECK (CHAR_LENGTH(TRIM(merchant_id)) > 0),
    CONSTRAINT chk_agent_idem_method CHECK (REGEXP_LIKE(http_method, '^[A-Z]{3,7}$', 'c')),
    CONSTRAINT chk_agent_idem_path CHECK (LEFT(resource_path, 1) = '/' AND resource_path NOT LIKE '%?%'),
    CONSTRAINT chk_agent_idem_key CHECK (idempotency_key REGEXP
        '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'),
    CONSTRAINT chk_agent_idem_digest CHECK (request_digest REGEXP '^[0-9a-fA-F]{64}$'),
    CONSTRAINT chk_agent_idem_status CHECK (response_status BETWEEN 200 AND 299),
    CONSTRAINT chk_agent_idem_body CHECK (JSON_VALID(response_body)),
    CONSTRAINT chk_agent_idem_expiry CHECK (checkout_session_id IS NOT NULL OR expires_at IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE shop_order ADD COLUMN checkout_session_id BIGINT NULL,
  ADD UNIQUE KEY uk_shop_order_checkout_session (checkout_session_id),
  ADD CONSTRAINT fk_shop_order_checkout_session FOREIGN KEY (checkout_session_id) REFERENCES agent_checkout_session (id);

DELIMITER //
-- A session is always opened IN_PROGRESS.
CREATE TRIGGER trg_agent_session_insert BEFORE INSERT ON agent_checkout_session
FOR EACH ROW
BEGIN
  IF NEW.status <> 'IN_PROGRESS' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a checkout session starts IN_PROGRESS';
  END IF;
END//
-- Identity never changes; a terminal session is frozen; COMPLETED must point at the order created from it.
CREATE TRIGGER trg_agent_session_update BEFORE UPDATE ON agent_checkout_session
FOR EACH ROW
BEGIN
  IF NEW.public_id <> OLD.public_id OR NEW.merchant_id <> OLD.merchant_id OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'checkout session identity is immutable';
  END IF;
  IF OLD.status <> 'IN_PROGRESS' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a terminal checkout session cannot change';
  END IF;
  IF NEW.status = 'COMPLETED' AND NOT EXISTS (
       SELECT 1 FROM shop_order WHERE id = NEW.order_id AND checkout_session_id = NEW.id) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a completed session must point at the order created from it';
  END IF;
END//
-- Retention: once a session ends, its receipts live 24 h longer, counted from the terminal time.
CREATE TRIGGER trg_agent_session_after_update AFTER UPDATE ON agent_checkout_session
FOR EACH ROW
BEGIN
  IF OLD.status = 'IN_PROGRESS' AND NEW.status <> 'IN_PROGRESS' THEN
    UPDATE agent_idempotency_record
       SET expires_at = COALESCE(NEW.completed_at, NEW.canceled_at) + INTERVAL 24 HOUR
     WHERE checkout_session_id = NEW.id;
  END IF;
END//
CREATE TRIGGER trg_agent_session_delete BEFORE DELETE ON agent_checkout_session
FOR EACH ROW
BEGIN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'checkout sessions are kept for life';
END//

-- The retention rule is applied on insert, whatever the caller sent in expires_at.
CREATE TRIGGER trg_agent_idem_insert BEFORE INSERT ON agent_idempotency_record
FOR EACH ROW
BEGIN
  DECLARE s_status VARCHAR(20);
  DECLARE s_terminal DATETIME(6);
  IF NEW.checkout_session_id IS NULL THEN
    SET NEW.expires_at = NEW.created_at + INTERVAL 24 HOUR;
  ELSE
    SELECT status, COALESCE(completed_at, canceled_at) INTO s_status, s_terminal
      FROM agent_checkout_session WHERE id = NEW.checkout_session_id;
    IF s_status IS NULL OR s_status = 'IN_PROGRESS' THEN
      SET NEW.expires_at = NULL;
    ELSE
      SET NEW.expires_at = s_terminal + INTERVAL 24 HOUR;
    END IF;
  END IF;
END//
-- A replay must return the first response forever: only expires_at may move.
CREATE TRIGGER trg_agent_idem_update BEFORE UPDATE ON agent_idempotency_record
FOR EACH ROW
BEGIN
  IF NOT (NEW.merchant_id = OLD.merchant_id AND NEW.http_method = OLD.http_method
          AND NEW.resource_path = OLD.resource_path AND NEW.idempotency_key = OLD.idempotency_key
          AND NEW.request_digest = OLD.request_digest AND NEW.response_status = OLD.response_status
          AND NEW.response_body = OLD.response_body AND NEW.checkout_session_id <=> OLD.checkout_session_id
          AND NEW.created_at = OLD.created_at) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a stored idempotent response cannot be edited';
  END IF;
END//
-- No clean-up before the retention time, and never while the session is still in progress (expires_at is NULL).
CREATE TRIGGER trg_agent_idem_delete BEFORE DELETE ON agent_idempotency_record
FOR EACH ROW
BEGIN
  IF OLD.expires_at IS NULL OR OLD.expires_at > NOW(6) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an idempotent response is kept until its retention time';
  END IF;
END//

-- One session creates at most one order, the link is set when the order is written and never changes, and only an
-- IN_PROGRESS session can be turned into an order.
CREATE TRIGGER trg_shop_order_session_insert BEFORE INSERT ON shop_order
FOR EACH ROW
BEGIN
  DECLARE s_status VARCHAR(20);
  IF NEW.checkout_session_id IS NOT NULL THEN
    SELECT status INTO s_status FROM agent_checkout_session WHERE id = NEW.checkout_session_id;
    IF s_status IS NULL OR s_status <> 'IN_PROGRESS' THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an order can only be created from an in-progress checkout session';
    END IF;
  END IF;
END//
CREATE TRIGGER trg_shop_order_session_update BEFORE UPDATE ON shop_order
FOR EACH ROW
BEGIN
  IF NOT (NEW.checkout_session_id <=> OLD.checkout_session_id) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'the checkout session of an order cannot change';
  END IF;
END//
DELIMITER ;

-- ======================= Agent+ order contract 'A' (V12, AG-V12) =======================
-- Contract version A is an order created by an Agent checkout: it has the challenge-C lifecycle (payment, 24 h expiry,
-- cancellation, refund, after-sale) but may be created WITHOUT a delivery address. It must come from exactly one checkout
-- session and Web orders must not have one. The address checks, guard trigger and payment/refund/after-sale triggers
-- above already accept A. The address may be supplied once before shipping and is required to ship or complete.
ALTER TABLE shop_order ADD CONSTRAINT chk_shop_order_agent CHECK ((contract_version = 'A') = (checkout_session_id IS NOT NULL));

-- ======================= Agent+ ACP Cart (V13, AG-014) =======================
-- Stage-2 tables (created empty; nothing writes to them until the stage-1 gate has passed and AG-007/AG-008 ship).
-- agent_cart is one platform cart isolated by merchant_id (lookups are always by merchant + public_id); agent_cart_item
-- holds its lines with price/name snapshots in cents. A cancelled cart and its lines are frozen and kept for life.
CREATE TABLE agent_cart (
    id BIGINT NOT NULL AUTO_INCREMENT,
    public_id VARCHAR(40) NOT NULL,
    merchant_id VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'IN_PROGRESS',
    currency CHAR(3) NOT NULL DEFAULT 'CNY',
    buyer_json LONGTEXT NOT NULL DEFAULT ('{}'),
    expires_at DATETIME(6) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    canceled_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_cart_public (public_id),
    KEY idx_agent_cart_merchant (merchant_id, id),
    KEY idx_agent_cart_expiry (status, expires_at),
    CONSTRAINT chk_agent_cart_public CHECK (public_id REGEXP '^[A-Za-z0-9_-]{3,40}$'),
    CONSTRAINT chk_agent_cart_merchant CHECK (CHAR_LENGTH(TRIM(merchant_id)) > 0),
    CONSTRAINT chk_agent_cart_currency CHECK (currency = 'CNY'),
    CONSTRAINT chk_agent_cart_buyer CHECK (JSON_VALID(buyer_json) AND JSON_TYPE(buyer_json) = 'OBJECT'),
    CONSTRAINT chk_agent_cart_version CHECK (version >= 0),
    CONSTRAINT chk_agent_cart_state CHECK (
        (status = 'IN_PROGRESS' AND canceled_at IS NULL) OR
        (status = 'CANCELED' AND canceled_at IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE agent_cart_item (
    id BIGINT NOT NULL AUTO_INCREMENT,
    cart_id BIGINT NOT NULL,
    position INT NOT NULL,
    product_id BIGINT NOT NULL,
    product_name_snapshot VARCHAR(200) NOT NULL,
    unit_price_cents BIGINT NOT NULL,
    quantity LONGTEXT NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_cart_item_product (cart_id, product_id),
    UNIQUE KEY uk_agent_cart_item_position (cart_id, position),
    KEY idx_agent_cart_item_product (product_id),
    CONSTRAINT fk_agent_cart_item_cart FOREIGN KEY (cart_id) REFERENCES agent_cart (id),
    CONSTRAINT fk_agent_cart_item_product FOREIGN KEY (product_id) REFERENCES product (id),
    CONSTRAINT chk_agent_cart_item_position CHECK (position >= 0),
    CONSTRAINT chk_agent_cart_item_price CHECK (unit_price_cents > 0),
    CONSTRAINT chk_agent_cart_item_quantity CHECK (
        quantity <> '' AND quantity NOT REGEXP '[^0-9]' AND quantity NOT LIKE '0%')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

DELIMITER //
-- A cart is always opened IN_PROGRESS, at version 0.
CREATE TRIGGER trg_agent_cart_insert BEFORE INSERT ON agent_cart
FOR EACH ROW
BEGIN
  IF NEW.status <> 'IN_PROGRESS' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a cart starts IN_PROGRESS';
  END IF;
END//
-- Identity never changes, a cancelled cart is frozen, the version only moves forward.
CREATE TRIGGER trg_agent_cart_update BEFORE UPDATE ON agent_cart
FOR EACH ROW
BEGIN
  IF NEW.public_id <> OLD.public_id OR NEW.merchant_id <> OLD.merchant_id OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'cart identity is immutable';
  END IF;
  IF OLD.status <> 'IN_PROGRESS' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a cancelled cart cannot change';
  END IF;
  IF NEW.version < OLD.version THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a cart version cannot go back';
  END IF;
END//
CREATE TRIGGER trg_agent_cart_delete BEFORE DELETE ON agent_cart
FOR EACH ROW
BEGIN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'carts are kept for life';
END//

-- Lines can only be written while their cart is IN_PROGRESS; a line never moves to another cart.
CREATE TRIGGER trg_agent_cart_item_insert BEFORE INSERT ON agent_cart_item
FOR EACH ROW
BEGIN
  DECLARE c_status VARCHAR(20);
  SELECT status INTO c_status FROM agent_cart WHERE id = NEW.cart_id;
  IF c_status IS NULL OR c_status <> 'IN_PROGRESS' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'lines can only be written to an in-progress cart';
  END IF;
END//
CREATE TRIGGER trg_agent_cart_item_update BEFORE UPDATE ON agent_cart_item
FOR EACH ROW
BEGIN
  DECLARE c_status VARCHAR(20);
  IF NEW.cart_id <> OLD.cart_id THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a cart line cannot move to another cart';
  END IF;
  SELECT status INTO c_status FROM agent_cart WHERE id = OLD.cart_id;
  IF c_status <> 'IN_PROGRESS' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'the lines of a cancelled cart cannot change';
  END IF;
END//
CREATE TRIGGER trg_agent_cart_item_delete BEFORE DELETE ON agent_cart_item
FOR EACH ROW
BEGIN
  DECLARE c_status VARCHAR(20);
  SELECT status INTO c_status FROM agent_cart WHERE id = OLD.cart_id;
  IF c_status <> 'IN_PROGRESS' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'the lines of a cancelled cart cannot be removed';
  END IF;
END//
DELIMITER ;

-- Phone identity (AG-016, V14). See db/migrations/V14__agent_phone_identity.sql for the rules.
CREATE TABLE phone_identity_lock (
    phone_normalized VARCHAR(11) NOT NULL,
    PRIMARY KEY (phone_normalized)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE customer_phone_conflict (
    id BIGINT NOT NULL AUTO_INCREMENT,
    phone_normalized VARCHAR(11) NOT NULL,
    customer_id BIGINT NOT NULL,
    reason VARCHAR(20) NOT NULL,
    detected_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    resolved_at DATETIME(6) NULL,
    resolution_note VARCHAR(500) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customer_phone_conflict (phone_normalized, customer_id),
    KEY idx_customer_phone_conflict_customer (customer_id),
    CONSTRAINT fk_customer_phone_conflict_customer FOREIGN KEY (customer_id) REFERENCES customer (id),
    CONSTRAINT chk_customer_phone_conflict_reason CHECK (reason IN ('DUPLICATE_PHONE', 'USERNAME_TAKEN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE phone_verification_code (
    id BIGINT NOT NULL AUTO_INCREMENT,
    phone_normalized VARCHAR(11) NOT NULL,
    code_hash VARCHAR(100) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    failed_attempts INT NOT NULL DEFAULT 0,
    consumed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    KEY idx_phone_verification_code_latest (phone_normalized, id),
    CONSTRAINT chk_phone_verification_code_attempts CHECK (failed_attempts >= 0),
    CONSTRAINT chk_phone_verification_code_window CHECK (expires_at > created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Agent+ merchant knowledge and chat audit (V15, AG-017).
CREATE TABLE agent_merchant_knowledge (
    id BIGINT NOT NULL AUTO_INCREMENT,
    category VARCHAR(20) NOT NULL,
    title VARCHAR(200) NOT NULL,
    content VARCHAR(4000) NOT NULL,
    published TINYINT(1) NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_knowledge_title (category, title),
    KEY idx_agent_knowledge_published (published, category, id),
    CONSTRAINT chk_agent_knowledge_category CHECK (
        category IN ('CUSTOMIZATION', 'MATERIAL_CRAFT', 'SHIPPING', 'PAYMENT', 'AFTER_SALE')),
    CONSTRAINT chk_agent_knowledge_title CHECK (CHAR_LENGTH(TRIM(title)) > 0),
    CONSTRAINT chk_agent_knowledge_content CHECK (CHAR_LENGTH(TRIM(content)) > 0),
    CONSTRAINT chk_agent_knowledge_version CHECK (version >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE agent_chat_audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    source VARCHAR(10) NOT NULL DEFAULT 'PLATFORM',
    merchant_id VARCHAR(64) NULL,
    session_id VARCHAR(2000) NOT NULL,
    trace_id VARCHAR(64) NULL,
    provider VARCHAR(40) NULL,
    model VARCHAR(80) NULL,
    model_called TINYINT(1) NOT NULL DEFAULT 0,
    latency_ms INT NOT NULL,
    prompt_tokens INT NULL,
    completion_tokens INT NULL,
    upstream_request_id VARCHAR(128) NULL,
    fallback_used TINYINT(1) NOT NULL DEFAULT 0,
    fallback_reason VARCHAR(40) NULL,
    guard_blocked TINYINT(1) NOT NULL DEFAULT 0,
    guard_reason VARCHAR(40) NULL,
    fault_injected VARCHAR(40) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_agent_audit_created (created_at, id),
    KEY idx_agent_audit_session (session_id(191), id),
    KEY idx_agent_audit_source (source, id),
    KEY idx_agent_audit_fallback (fallback_used, id),
    KEY idx_agent_audit_guard (guard_blocked, id),
    CONSTRAINT chk_agent_audit_source CHECK (source IN ('PLATFORM', 'SANDBOX')),
    CONSTRAINT chk_agent_audit_session CHECK (CHAR_LENGTH(TRIM(session_id)) > 0),
    CONSTRAINT chk_agent_audit_latency CHECK (latency_ms >= 0),
    CONSTRAINT chk_agent_audit_tokens CHECK (
        (prompt_tokens IS NULL OR prompt_tokens >= 0) AND (completion_tokens IS NULL OR completion_tokens >= 0)),
    CONSTRAINT chk_agent_audit_guard CHECK (guard_blocked = 0 OR model_called = 0),
    CONSTRAINT chk_agent_audit_model CHECK (model_called = 0 OR provider IS NOT NULL),
    CONSTRAINT chk_agent_audit_fault CHECK (fault_injected IS NULL OR source = 'SANDBOX')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

