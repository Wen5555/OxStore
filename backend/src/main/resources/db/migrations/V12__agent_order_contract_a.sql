-- Agent+ order contract version 'A' (V12). Apply after V11; safe to repeat.
-- Contract: agent-srs.md §5.6 (A orders: allow paying without an address, require a valid address to ship or complete),
-- AG-000 §5. DDL commits implicitly: stop writes and back up first, and on failure restore the backup instead of
-- expecting an automatic rollback.
--
-- An A order is an order made by an Agent checkout. It lives like a challenge-C order (payment, 24 h unpaid expiry,
-- cancellation, refund, after-sale), with three differences enforced here, in the database:
--   * it must come from exactly one checkout session: (contract_version = 'A') = (checkout_session_id IS NOT NULL), so a
--     Web order never has a session and an A order always has one (V11 already makes the session unique per order);
--   * its delivery address may be absent at creation (all four columns NULL). The address can then be supplied ONCE, as
--     a complete record (recipient, phone and detail; region optional), while the order is not yet SHIPPED, COMPLETED or
--     CANCELLED. Afterwards it is immutable like every other address. SHIPPED and COMPLETED require a complete address;
--   * everything else about B and C is unchanged: B stays read-only history, C always has an address, and the contract
--     version of an existing order never changes.
-- The constraints are dropped and added again on each run, which re-checks every existing row (all B and C rows satisfy
-- the new rules, so nothing is rewritten). The four triggers are recreated; their bodies equal schema.sql.
DELIMITER //
DROP PROCEDURE IF EXISTS upgrade_oxstore_v12//
CREATE PROCEDURE upgrade_oxstore_v12()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'shop_order' AND column_name = 'checkout_session_id') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'V12 requires the complete V11 schema';
  END IF;

  IF EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_contract') THEN
    ALTER TABLE shop_order DROP CHECK chk_shop_order_contract;
  END IF;
  ALTER TABLE shop_order ADD CONSTRAINT chk_shop_order_contract CHECK (
          contract_version IN ('A', 'B', 'C') AND
          (contract_version <> 'B' OR status IN ('PLACED', 'CONFIRMED', 'PREPARED', 'SHIPPED', 'COMPLETED', 'CANCELLED')));
  IF EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_delivery') THEN
    ALTER TABLE shop_order DROP CHECK chk_shop_order_delivery;
  END IF;
  ALTER TABLE shop_order ADD CONSTRAINT chk_shop_order_delivery CHECK (
          (contract_version IN ('A', 'C') AND
           delivery_recipient IS NOT NULL AND CHAR_LENGTH(TRIM(delivery_recipient)) > 0 AND
           delivery_phone IS NOT NULL AND CHAR_LENGTH(TRIM(delivery_phone)) > 0 AND
           delivery_detail IS NOT NULL AND CHAR_LENGTH(TRIM(delivery_detail)) > 0 AND
           (delivery_region IS NULL OR CHAR_LENGTH(TRIM(delivery_region)) > 0)) OR
          (contract_version = 'B' AND delivery_recipient IS NULL AND delivery_phone IS NULL AND
           delivery_region IS NULL AND delivery_detail IS NULL) OR
          (contract_version = 'A' AND status NOT IN ('SHIPPED', 'COMPLETED') AND delivery_recipient IS NULL AND
           delivery_phone IS NULL AND delivery_region IS NULL AND delivery_detail IS NULL));
  IF EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_paid') THEN
    ALTER TABLE shop_order DROP CHECK chk_shop_order_paid;
  END IF;
  ALTER TABLE shop_order ADD CONSTRAINT chk_shop_order_paid CHECK (
          (contract_version = 'B' AND paid_at IS NULL AND active_payment_attempt_id IS NULL) OR
          (contract_version IN ('A', 'C') AND
           ((status IN ('PLACED', 'PENDING_PAYMENT') AND paid_at IS NULL) OR
            (status IN ('PAID', 'CONFIRMED', 'PREPARED', 'SHIPPED', 'COMPLETED') AND paid_at IS NOT NULL) OR
            status = 'CANCELLED') AND
           (paid_at IS NULL OR (paid_at >= created_at AND paid_at < created_at + INTERVAL 24 HOUR))));
  IF EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_cancel') THEN
    ALTER TABLE shop_order DROP CHECK chk_shop_order_cancel;
  END IF;
  ALTER TABLE shop_order ADD CONSTRAINT chk_shop_order_cancel CHECK (
          (status = 'CANCELLED' AND cancelled_by IS NOT NULL AND cancelled_by IN ('CUSTOMER', 'SELLER', 'SYSTEM') AND
           cancelled_at IS NOT NULL AND cancelled_at >= created_at AND
           (cancelled_by <> 'SYSTEM' OR
            (contract_version IN ('A', 'C') AND paid_at IS NULL AND cancelled_at >= created_at + INTERVAL 24 HOUR))) OR
          (status <> 'CANCELLED' AND cancelled_by IS NULL AND cancelled_at IS NULL AND cancel_reason IS NULL));
  IF EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_shop_order_agent') THEN
    ALTER TABLE shop_order DROP CHECK chk_shop_order_agent;
  END IF;
  ALTER TABLE shop_order ADD CONSTRAINT chk_shop_order_agent CHECK ((contract_version = 'A') = (checkout_session_id IS NOT NULL));
END//
DELIMITER ;
CALL upgrade_oxstore_v12();
DROP PROCEDURE upgrade_oxstore_v12;

DROP TRIGGER IF EXISTS trg_shop_order_guard;
DROP TRIGGER IF EXISTS trg_payment_success_insert;
DROP TRIGGER IF EXISTS trg_refund_record_insert;
DROP TRIGGER IF EXISTS trg_after_sale_insert;
DELIMITER //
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
DELIMITER ;
