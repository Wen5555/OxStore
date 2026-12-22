-- Agent+ phone identity (AG-016, PB-AG08/PB-AG09). Apply after V13; safe to repeat.
-- Contract: agent-srs.md §5.6, agent-ac-clarifications.md D-U01/D-U03, docs/iteration-agent/migrations.md.
-- DDL commits implicitly: stop writes and back up first, and on failure restore the backup instead of expecting an
-- automatic rollback.
--
-- Adds, without changing any existing value:
--   * customer.phone_normalized: the 11-digit mainland mobile number an account owns, unique, NULL when the account owns
--     none (not a mobile number, or a conflict that a person has not resolved yet). customer.phone stays as typed.
--   * customer_phone_conflict: the audit list of historic numbers that cannot be assigned automatically: several accounts
--     carry the number (DUPLICATE_PHONE), or an account's username is that number while its phone is not
--     (USERNAME_TAKEN). Nothing is merged, overwritten or picked by "first row wins"; while a row has resolved_at IS NULL
--     the application refuses to attribute that number to anyone.
--   * phone_identity_lock: one row per number, locked for the length of a transaction, so that registration, code login and
--     checkout resolve or create the account for a number one at a time.
--   * phone_verification_code: short-lived login codes, stored only as a password hash.
--
-- A number is "normalized" exactly as com.team.shop.domain.MobilePhones does it: drop spaces, tabs and hyphens, then
-- accept an optional +86 / 0086 / 86 prefix before 1[3-9] and nine digits.
DELIMITER //
DROP PROCEDURE IF EXISTS upgrade_oxstore_v14//
CREATE PROCEDURE upgrade_oxstore_v14()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.tables
      WHERE table_schema = DATABASE() AND table_name = 'agent_cart_item') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'V14 requires the complete V13 schema';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'customer' AND column_name = 'phone_normalized') THEN
    ALTER TABLE customer
      ADD COLUMN phone_normalized VARCHAR(11) NULL,
      ADD UNIQUE KEY uk_customer_phone_normalized (phone_normalized);
  END IF;

  CREATE TABLE IF NOT EXISTS phone_identity_lock (
      phone_normalized VARCHAR(11) NOT NULL,
      PRIMARY KEY (phone_normalized)
  ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

  CREATE TABLE IF NOT EXISTS customer_phone_conflict (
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

  CREATE TABLE IF NOT EXISTS phone_verification_code (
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

  -- Every account whose phone is a mobile number.
  DROP TEMPORARY TABLE IF EXISTS v14_phone;
  CREATE TEMPORARY TABLE v14_phone (customer_id BIGINT NOT NULL PRIMARY KEY, n VARCHAR(11) NOT NULL, KEY (n));
  INSERT INTO v14_phone (customer_id, n)
    SELECT id, RIGHT(REPLACE(REPLACE(REPLACE(phone, ' ', ''), CHAR(9 USING utf8mb4), ''), '-', ''), 11)
      FROM customer
     WHERE REPLACE(REPLACE(REPLACE(phone, ' ', ''), CHAR(9 USING utf8mb4), ''), '-', '')
           REGEXP '^([+]86|0086|86)?1[3-9][0-9]{9}$';

  -- The numbers that need a person.
  DROP TEMPORARY TABLE IF EXISTS v14_bad;
  CREATE TEMPORARY TABLE v14_bad (n VARCHAR(11) NOT NULL PRIMARY KEY, reason VARCHAR(20) NOT NULL);
  INSERT INTO v14_bad (n, reason)
    SELECT n, 'DUPLICATE_PHONE' FROM v14_phone GROUP BY n HAVING COUNT(*) > 1;
  INSERT IGNORE INTO v14_bad (n, reason)
    SELECT c.username, 'USERNAME_TAKEN'
      FROM customer c LEFT JOIN v14_phone p ON p.customer_id = c.id
     WHERE c.username REGEXP '^1[3-9][0-9]{9}$' AND (p.n IS NULL OR p.n <> c.username);

  START TRANSACTION;
  -- Both sides of a conflict are listed. A row that exists (resolved or not) is left alone, so repeating this is safe.
  INSERT IGNORE INTO customer_phone_conflict (phone_normalized, customer_id, reason)
    SELECT p.n, p.customer_id, b.reason FROM v14_phone p JOIN v14_bad b ON b.n = p.n;
  INSERT IGNORE INTO customer_phone_conflict (phone_normalized, customer_id, reason)
    SELECT c.username, c.id, 'USERNAME_TAKEN'
      FROM customer c JOIN v14_bad b ON b.n = c.username LEFT JOIN v14_phone p ON p.customer_id = c.id
     WHERE p.n IS NULL OR p.n <> c.username;
  -- Only numbers that were never in question are assigned; anything listed above belongs to whoever resolves it.
  UPDATE customer c JOIN v14_phone p ON p.customer_id = c.id
     SET c.phone_normalized = p.n
   WHERE c.phone_normalized IS NULL
     AND NOT EXISTS (SELECT 1 FROM customer_phone_conflict x WHERE x.phone_normalized = p.n);
  COMMIT;

  DROP TEMPORARY TABLE v14_phone;
  DROP TEMPORARY TABLE v14_bad;
END//
CALL upgrade_oxstore_v14()//
DROP PROCEDURE upgrade_oxstore_v14//
DELIMITER ;
