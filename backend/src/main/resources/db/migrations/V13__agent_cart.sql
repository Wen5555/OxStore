-- Agent+ ACP Cart and CartItem (AG-014, PB-AG05). Apply after V12; safe to repeat.
-- Contract: docs/iteration-agent/AG-000-公共开发约定.md, agent-srs.md §5.1.1 (Cart), agent-ac-clarifications.md D-U16.
-- DDL commits implicitly: stop writes and back up first, and on failure restore the backup instead of expecting an
-- automatic rollback. Stage 2 (carts) is still behind the stage-1 gate: these tables are created empty and nothing in the
-- application writes to them until AG-007/AG-008 are released.
--
-- Adds two tables; nothing existing is touched:
--   * agent_cart: one platform cart. public_id is what the platform sees (cart_...). merchant_id isolates merchants: every
--     lookup is by (merchant_id, public_id), never by public_id alone. Status is IN_PROGRESS or CANCELED. "Expired" is not a
--     status: it is expires_at <= now (NULL means no expiry, which a successful PUT may restore); the application answers
--     404 CART_NOT_FOUND for a cancelled or expired cart. version counts successful updates (optimistic
--     concurrency on top of the row lock the application takes when it replaces or cancels a cart).
--   * agent_cart_item: the lines of a cart, in the platform's order (position), each with its own snapshot of the product
--     name and unit price in cents taken when the line was written. Quantity is a canonical positive integer kept as text
--     (like order_item), so it never loses digits. A product appears at most once per cart (no duplicate lines).
--
-- Cancelling keeps the cart and its lines for life: the final snapshot returned by cancel stays traceable. A cancelled cart
-- and its lines are frozen (triggers), and carts are never deleted. Items of an IN_PROGRESS cart can be replaced, because
-- PUT replaces the whole list: delete the old lines, then insert the new ones, in one transaction.
--
-- No stock is reserved and no price is authoritative here: a cart only estimates (AG-000: Cart estimates, Checkout deducts).
DELIMITER //
DROP PROCEDURE IF EXISTS upgrade_oxstore_v13//
CREATE PROCEDURE upgrade_oxstore_v13()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.table_constraints
      WHERE constraint_schema = DATABASE() AND table_name = 'shop_order' AND constraint_name = 'chk_shop_order_agent') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'V13 requires the complete V12 schema';
  END IF;

  CREATE TABLE IF NOT EXISTS agent_cart (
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

  CREATE TABLE IF NOT EXISTS agent_cart_item (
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
END//
DELIMITER ;
CALL upgrade_oxstore_v13();
DROP PROCEDURE upgrade_oxstore_v13;

-- Triggers are dropped and recreated so a repeat run leaves exactly one copy of each.
DROP TRIGGER IF EXISTS trg_agent_cart_insert;
DROP TRIGGER IF EXISTS trg_agent_cart_update;
DROP TRIGGER IF EXISTS trg_agent_cart_delete;
DROP TRIGGER IF EXISTS trg_agent_cart_item_insert;
DROP TRIGGER IF EXISTS trg_agent_cart_item_update;
DROP TRIGGER IF EXISTS trg_agent_cart_item_delete;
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
