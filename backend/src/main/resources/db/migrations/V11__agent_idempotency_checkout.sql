-- Agent+ idempotency receipts and checkout sessions (AG-015, PB-AG02/PB-AG07). Apply after V10; safe to repeat.
-- Contract: docs/iteration-agent/AG-000-公共开发约定.md §5, agent-srs.md §5.1/§5.4. DDL commits implicitly: stop writes and
-- back up first, and on failure restore the backup instead of expecting an automatic rollback.
--
-- Adds two tables and one nullable column; nothing existing is rewritten:
--   * agent_idempotency_record: one successful (2xx) response per (merchant, method, resource path, key). The request
--     digest tells a replay from a conflicting reuse. 4xx/5xx are never stored. The row cannot be edited (a replay must
--     return the first response forever); only expires_at moves, and only through the retention rule below.
--   * agent_checkout_session: the authoritative session. lines_json is the full-replace line list in the order the
--     platform sent it, each line carrying its own unit price snapshot in cents (shape checked by the application;
--     MySQL checks it is a non-empty JSON array). Terminal sessions (COMPLETED/CANCELED) are immutable and are never
--     deleted, so an order reference survives even after receipts are purged.
--   * shop_order.checkout_session_id: NULL for every existing order; unique, so one session creates at most one order.
--
-- Retention (the database owns it so no code path can get it wrong): a receipt tied to a session has no expiry while the
-- session is IN_PROGRESS and expires 24 h after the session's terminal time; a receipt without a session expires 24 h
-- after it was written. A receipt may be deleted only after its expires_at.
--
-- NOT done here (no task card owns it yet; see the PR): contract_version 'A' for Agent orders. V9's chk_shop_order_*
-- constraints and trg_shop_order_guard only know B and C, so an Agent order cannot be inserted until that is extended.
DELIMITER //
DROP PROCEDURE IF EXISTS upgrade_oxstore_v11//
CREATE PROCEDURE upgrade_oxstore_v11()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'sku') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'V11 requires the complete V10 schema';
  END IF;

  CREATE TABLE IF NOT EXISTS agent_checkout_session (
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

  CREATE TABLE IF NOT EXISTS agent_idempotency_record (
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

  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'shop_order' AND column_name = 'checkout_session_id') THEN
    ALTER TABLE shop_order ADD COLUMN checkout_session_id BIGINT NULL;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.statistics
      WHERE table_schema = DATABASE() AND table_name = 'shop_order' AND index_name = 'uk_shop_order_checkout_session') THEN
    ALTER TABLE shop_order ADD UNIQUE KEY uk_shop_order_checkout_session (checkout_session_id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.table_constraints
      WHERE constraint_schema = DATABASE() AND table_name = 'shop_order' AND constraint_name = 'fk_shop_order_checkout_session') THEN
    ALTER TABLE shop_order ADD CONSTRAINT fk_shop_order_checkout_session
      FOREIGN KEY (checkout_session_id) REFERENCES agent_checkout_session (id);
  END IF;
END//
DELIMITER ;
CALL upgrade_oxstore_v11();
DROP PROCEDURE upgrade_oxstore_v11;

-- Triggers are dropped and recreated so a repeat run leaves exactly one copy of each.
DROP TRIGGER IF EXISTS trg_agent_session_insert;
DROP TRIGGER IF EXISTS trg_agent_session_update;
DROP TRIGGER IF EXISTS trg_agent_session_after_update;
DROP TRIGGER IF EXISTS trg_agent_session_delete;
DROP TRIGGER IF EXISTS trg_agent_idem_insert;
DROP TRIGGER IF EXISTS trg_agent_idem_update;
DROP TRIGGER IF EXISTS trg_agent_idem_delete;
DROP TRIGGER IF EXISTS trg_shop_order_session_insert;
DROP TRIGGER IF EXISTS trg_shop_order_session_update;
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
