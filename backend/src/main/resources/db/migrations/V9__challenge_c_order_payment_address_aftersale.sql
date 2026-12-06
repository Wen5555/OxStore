-- Challenge C model (C-001 order/payment/refund/logistics, C-002 address book, C-003 after-sale);
-- contract: docs/iterationC/C-000-公共开发约定.md §3-§5, §7. Apply after V8; safe to repeat.
-- DDL commits implicitly: stop writes and back up first (scripts/migrate_challenge_c.py does both) and on
-- failure restore the backup instead of expecting an automatic rollback.
--
-- Existing shop_order rows become contract_version='B' (history, read-only by contract); the column default is
-- then switched to 'C' so every new order is a challenge-C order. No row is rewritten otherwise: B orders keep
-- their status, order number, snapshots, stock and cancellation record.
--
-- Rules enforced here are single-row facts or comparisons against immutable columns of another row. Business
-- exclusion between concurrent actors (cancel vs ship, cancel vs after-sale, pay vs cancel) is NOT a database
-- rule: it is decided in the service under the lock order customer -> order -> related rows -> product id asc.
DELIMITER //
DROP PROCEDURE IF EXISTS upgrade_oxstore_v9//
CREATE PROCEDURE upgrade_oxstore_v9()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'operation_receipt' AND column_name = 'request_hash') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'V9 requires the complete V7 schema';
  END IF;

  -- ---------------------------------------------------------------------------------------------
  -- shop_order: contract version, payment time, active attempt, immutable delivery address (C-001)
  -- ---------------------------------------------------------------------------------------------
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'shop_order' AND column_name = 'contract_version') THEN
    ALTER TABLE shop_order
      ADD COLUMN contract_version CHAR(1) NOT NULL DEFAULT 'B',
      ADD COLUMN paid_at DATETIME(6) NULL,
      ADD COLUMN active_payment_attempt_id BIGINT NULL,
      ADD COLUMN delivery_recipient LONGTEXT NULL,
      ADD COLUMN delivery_phone LONGTEXT NULL,
      ADD COLUMN delivery_region LONGTEXT NULL,
      ADD COLUMN delivery_detail LONGTEXT NULL;
  END IF;
  -- Rows that existed before this version are B (set by the DEFAULT above); from now on the default is C.
  ALTER TABLE shop_order ALTER COLUMN contract_version SET DEFAULT 'C';

  IF NOT EXISTS (SELECT 1 FROM information_schema.statistics
      WHERE table_schema = DATABASE() AND table_name = 'shop_order' AND index_name = 'idx_shop_order_status_time') THEN
    ALTER TABLE shop_order ADD KEY idx_shop_order_status_time (status, created_at, id);
  END IF;

  -- chk_shop_order_status / chk_shop_order_cancel: replaced once (detected by the new literals).
  IF EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_status'
        AND check_clause NOT LIKE '%PENDING_PAYMENT%') THEN
    ALTER TABLE shop_order DROP CHECK chk_shop_order_status;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_status') THEN
    ALTER TABLE shop_order ADD CONSTRAINT chk_shop_order_status CHECK (status IN
      ('PLACED', 'PENDING_PAYMENT', 'PAID', 'CONFIRMED', 'PREPARED', 'SHIPPED', 'COMPLETED', 'CANCELLED'));
  END IF;
  IF EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_cancel'
        AND check_clause NOT LIKE '%SYSTEM%') THEN
    ALTER TABLE shop_order DROP CHECK chk_shop_order_cancel;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_cancel') THEN
    -- SYSTEM is the unpaid 24h expiry only: challenge-C order, never paid, cancelled at or after createdAt+24h.
    ALTER TABLE shop_order ADD CONSTRAINT chk_shop_order_cancel CHECK (
      (status = 'CANCELLED' AND cancelled_by IS NOT NULL AND cancelled_by IN ('CUSTOMER', 'SELLER', 'SYSTEM') AND
       cancelled_at IS NOT NULL AND cancelled_at >= created_at AND
       (cancelled_by <> 'SYSTEM' OR
        (contract_version = 'C' AND paid_at IS NULL AND cancelled_at >= created_at + INTERVAL 24 HOUR))) OR
      (status <> 'CANCELLED' AND cancelled_by IS NULL AND cancelled_at IS NULL AND cancel_reason IS NULL));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_contract') THEN
    ALTER TABLE shop_order ADD CONSTRAINT chk_shop_order_contract CHECK (
      contract_version IN ('B', 'C') AND
      (contract_version = 'C' OR status IN ('PLACED', 'CONFIRMED', 'PREPARED', 'SHIPPED', 'COMPLETED', 'CANCELLED')));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_delivery') THEN
    ALTER TABLE shop_order ADD CONSTRAINT chk_shop_order_delivery CHECK (
      (contract_version = 'C' AND
       delivery_recipient IS NOT NULL AND CHAR_LENGTH(TRIM(delivery_recipient)) > 0 AND
       delivery_phone IS NOT NULL AND CHAR_LENGTH(TRIM(delivery_phone)) > 0 AND
       delivery_detail IS NOT NULL AND CHAR_LENGTH(TRIM(delivery_detail)) > 0 AND
       (delivery_region IS NULL OR CHAR_LENGTH(TRIM(delivery_region)) > 0)) OR
      (contract_version = 'B' AND delivery_recipient IS NULL AND delivery_phone IS NULL AND
       delivery_region IS NULL AND delivery_detail IS NULL));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_paid') THEN
    -- B: never paid. C: paid_at present from PAID on (and kept after a paid cancellation), absent before;
    -- a payment is only accepted strictly before createdAt+24h.
    ALTER TABLE shop_order ADD CONSTRAINT chk_shop_order_paid CHECK (
      (contract_version = 'B' AND paid_at IS NULL AND active_payment_attempt_id IS NULL) OR
      (contract_version = 'C' AND
       ((status IN ('PLACED', 'PENDING_PAYMENT') AND paid_at IS NULL) OR
        (status IN ('PAID', 'CONFIRMED', 'PREPARED', 'SHIPPED', 'COMPLETED') AND paid_at IS NOT NULL) OR
        status = 'CANCELLED') AND
       (paid_at IS NULL OR (paid_at >= created_at AND paid_at < created_at + INTERVAL 24 HOUR))));
  END IF;

  -- ---------------------------------------------------------------------------------------------
  -- checkout_confirmation: consumed marker, written in the order-creating transaction (C-000 §3.2)
  -- ---------------------------------------------------------------------------------------------
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'checkout_confirmation' AND column_name = 'consumed_at') THEN
    ALTER TABLE checkout_confirmation
      ADD COLUMN consumed_at DATETIME(6) NULL,
      ADD COLUMN consumed_order_id BIGINT NULL;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.table_constraints
      WHERE constraint_schema = DATABASE() AND table_name = 'checkout_confirmation' AND constraint_name = 'uk_confirmation_consumed_order') THEN
    ALTER TABLE checkout_confirmation
      ADD UNIQUE KEY uk_confirmation_consumed_order (consumed_order_id),
      ADD CONSTRAINT fk_confirmation_consumed_order FOREIGN KEY (consumed_order_id) REFERENCES shop_order (id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_confirmation_consumed') THEN
    ALTER TABLE checkout_confirmation ADD CONSTRAINT chk_confirmation_consumed CHECK (
      (consumed_at IS NULL AND consumed_order_id IS NULL) OR (consumed_at IS NOT NULL AND consumed_order_id IS NOT NULL));
  END IF;

  -- operation_receipt: after-sale submission also needs an idempotency receipt (C-000 §5.1, §6).
  IF EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_receipt_type'
        AND check_clause NOT LIKE '%AFTER_SALE_SUBMIT%') THEN
    ALTER TABLE operation_receipt DROP CHECK chk_receipt_type;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_receipt_type') THEN
    ALTER TABLE operation_receipt ADD CONSTRAINT chk_receipt_type CHECK (operation_type IN
      ('CART_ADD', 'CHECKOUT', 'MOVE_TO_FAVORITES', 'AFTER_SALE_SUBMIT'));
  END IF;
END//
DELIMITER ;
CALL upgrade_oxstore_v9();
DROP PROCEDURE upgrade_oxstore_v9;

-- C-002: address book. At most one default per customer (generated column + unique key); order delivery
-- addresses are copied into shop_order and never reference this table, so deleting an address changes no order.
-- Text columns are LONGTEXT (no 64 KB cap): no length, phone-format or count limit is a business rule (C-000 §3).
CREATE TABLE IF NOT EXISTS customer_address (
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
CREATE TABLE IF NOT EXISTS payment_attempt (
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
SET @oxstore_v9_fk := (SELECT COUNT(*) FROM information_schema.table_constraints
    WHERE constraint_schema = DATABASE() AND table_name = 'shop_order' AND constraint_name = 'fk_shop_order_active_attempt');
SET @oxstore_v9_sql := IF(@oxstore_v9_fk = 0,
    'ALTER TABLE shop_order ADD CONSTRAINT fk_shop_order_active_attempt FOREIGN KEY (active_payment_attempt_id) REFERENCES payment_attempt (id)',
    'DO 0');
PREPARE oxstore_v9_stmt FROM @oxstore_v9_sql;
EXECUTE oxstore_v9_stmt;
DEALLOCATE PREPARE oxstore_v9_stmt;

-- C-000 §5.3: provider events are persisted before the order accepts them, so a lost response or a restart
-- can be replayed (processed_at NULL = not yet confirmed locally). The event key makes replays idempotent.
CREATE TABLE IF NOT EXISTS payment_provider_event (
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
CREATE TABLE IF NOT EXISTS payment_success (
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
CREATE TABLE IF NOT EXISTS refund_record (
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
CREATE TABLE IF NOT EXISTS logistics_carrier (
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
CREATE TABLE IF NOT EXISTS order_logistics (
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
CREATE TABLE IF NOT EXISTS after_sale_application (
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
CREATE TABLE IF NOT EXISTS after_sale_attachment (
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
-- Triggers (all recreated, so a repeat run converges on the same set).
-- ---------------------------------------------------------------------------------------------------------
DROP TRIGGER IF EXISTS trg_shop_order_guard;
DROP TRIGGER IF EXISTS trg_customer_address_guard;
DROP TRIGGER IF EXISTS trg_payment_attempt_guard;
DROP TRIGGER IF EXISTS trg_payment_provider_event_guard;
DROP TRIGGER IF EXISTS trg_payment_success_insert;
DROP TRIGGER IF EXISTS trg_payment_success_update;
DROP TRIGGER IF EXISTS trg_payment_success_delete;
DROP TRIGGER IF EXISTS trg_refund_record_insert;
DROP TRIGGER IF EXISTS trg_refund_record_update;
DROP TRIGGER IF EXISTS trg_refund_record_delete;
DROP TRIGGER IF EXISTS trg_order_logistics_guard;
DROP TRIGGER IF EXISTS trg_after_sale_insert;
DROP TRIGGER IF EXISTS trg_after_sale_update;
DROP TRIGGER IF EXISTS trg_after_sale_delete;
DROP TRIGGER IF EXISTS trg_after_sale_attachment_update;
DROP TRIGGER IF EXISTS trg_after_sale_attachment_delete;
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
  IF NEW.contract_version <> OLD.contract_version
     OR NOT (NEW.delivery_recipient <=> OLD.delivery_recipient) OR NOT (NEW.delivery_phone <=> OLD.delivery_phone)
     OR NOT (NEW.delivery_region <=> OLD.delivery_region) OR NOT (NEW.delivery_detail <=> OLD.delivery_detail) THEN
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
  IF o_contract IS NULL OR o_contract <> 'C' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'payments exist only for challenge-C orders';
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
  IF o_contract IS NULL OR o_contract <> 'C' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'refunds exist only for challenge-C orders';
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
  IF o_contract <> 'C' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'after-sale applies to challenge-C orders only';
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
