-- Agent+ product catalog model (AG-013, PB-AG03): SKU, SPU grouping, flat attributes, customization flag, updated_at.
-- Contract: docs/iteration-agent/AG-000-公共开发约定.md, agent-srs.md §5.6. Apply after V9; safe to repeat.
-- DDL commits implicitly: stop writes and back up first, and on failure restore the backup instead of expecting
-- an automatic rollback.
--
-- Model: one product row is one directly purchasable variant. Its id is the variant id the platform sees; the SKU
-- is the merchant-visible code; spu_code groups the rows of one model. Nothing here changes price, stock, status or
-- the selling mode, so Web trading, auctions and the challenge-C order chain are untouched.
--
-- Existing rows are not given invented facts:
--   * sku      = OX-<id padded to 8 digits>, derived from the id only;
--   * spu_code = SPU-<id padded to 8 digits>, so every old product is its own group (no grouping is claimed);
--   * attributes_json = '{}' (no colour/capacity/etc. is guessed);
--   * requires_customization = 0 (the seller marks free-form custom items later, AG-036);
--   * updated_at = status_updated_at, else published_at (the last time the row is known to have changed).
-- New rows that do not name these columns get collision-free defaults (UUID_SHORT), so older SQL tools and
-- fixtures that insert a product keep working; the application sets all five explicitly.
--
-- attributes_json is a flat JSON object (CHECK: valid JSON and an object). That every value is a single string,
-- and that no value is nested, is enforced by the application (AG-036); MySQL cannot express it in a CHECK.
-- updated_at moves on every UPDATE of the row (stock, status, price, text), which is what Feed reports.
DELIMITER //
DROP PROCEDURE IF EXISTS upgrade_oxstore_v10//
CREATE PROCEDURE upgrade_oxstore_v10()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'shop_order' AND column_name = 'contract_version') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'V10 requires the complete V9 schema';
  END IF;

  -- Columns first as NULLable, so existing rows can be filled before the NOT NULL rule applies.
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'sku') THEN
    ALTER TABLE product ADD COLUMN sku VARCHAR(64) NULL;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'spu_code') THEN
    ALTER TABLE product ADD COLUMN spu_code VARCHAR(64) NULL;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'attributes_json') THEN
    ALTER TABLE product ADD COLUMN attributes_json LONGTEXT NULL;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'requires_customization') THEN
    ALTER TABLE product ADD COLUMN requires_customization TINYINT(1) NOT NULL DEFAULT 0;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema = DATABASE() AND table_name = 'product' AND column_name = 'updated_at') THEN
    ALTER TABLE product ADD COLUMN updated_at DATETIME(6) NULL;
  END IF;

  -- Fill only rows that lack a value (a second run finds none). updated_at is named explicitly so the
  -- ON UPDATE rule below, once active, cannot stamp the migration time on old rows.
  -- Zero-pad to at least 8 digits WITHOUT cutting longer ids (LPAD would truncate them and make two ids collide).
  UPDATE product
     SET sku = IFNULL(sku, CONCAT('OX-', REPEAT('0', GREATEST(0, 8 - CHAR_LENGTH(id))), id)),
         spu_code = IFNULL(spu_code, CONCAT('SPU-', REPEAT('0', GREATEST(0, 8 - CHAR_LENGTH(id))), id)),
         attributes_json = IFNULL(attributes_json, '{}'),
         updated_at = IFNULL(updated_at, COALESCE(status_updated_at, published_at))
   WHERE sku IS NULL OR spu_code IS NULL OR attributes_json IS NULL OR updated_at IS NULL;

  -- Tighten: NOT NULL, defaults for writers that do not name the columns, and the automatic updated_at.
  ALTER TABLE product
    MODIFY COLUMN sku VARCHAR(64) NOT NULL DEFAULT (CONCAT('OX-', UUID_SHORT())),
    MODIFY COLUMN spu_code VARCHAR(64) NOT NULL DEFAULT (CONCAT('SPU-', UUID_SHORT())),
    MODIFY COLUMN attributes_json LONGTEXT NOT NULL DEFAULT ('{}'),
    MODIFY COLUMN updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6);

  IF NOT EXISTS (SELECT 1 FROM information_schema.statistics
      WHERE table_schema = DATABASE() AND table_name = 'product' AND index_name = 'uk_product_sku') THEN
    ALTER TABLE product ADD UNIQUE KEY uk_product_sku (sku);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.statistics
      WHERE table_schema = DATABASE() AND table_name = 'product' AND index_name = 'idx_product_spu') THEN
    ALTER TABLE product ADD KEY idx_product_spu (spu_code, id);
  END IF;
  -- Feed pages by id over online fixed-price rows and reports the last change.
  IF NOT EXISTS (SELECT 1 FROM information_schema.statistics
      WHERE table_schema = DATABASE() AND table_name = 'product' AND index_name = 'idx_product_updated') THEN
    ALTER TABLE product ADD KEY idx_product_updated (updated_at, id);
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_product_sku') THEN
    ALTER TABLE product ADD CONSTRAINT chk_product_sku CHECK (CHAR_LENGTH(TRIM(sku)) > 0 AND sku = TRIM(sku));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_product_spu') THEN
    ALTER TABLE product ADD CONSTRAINT chk_product_spu CHECK (CHAR_LENGTH(TRIM(spu_code)) > 0 AND spu_code = TRIM(spu_code));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_product_attributes') THEN
    ALTER TABLE product ADD CONSTRAINT chk_product_attributes CHECK (
      JSON_VALID(attributes_json) AND JSON_TYPE(attributes_json) = 'OBJECT');
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.check_constraints
      WHERE constraint_schema = DATABASE() AND constraint_name = 'chk_product_customization') THEN
    ALTER TABLE product ADD CONSTRAINT chk_product_customization CHECK (requires_customization IN (0, 1));
  END IF;
END//
DELIMITER ;
CALL upgrade_oxstore_v10();
DROP PROCEDURE upgrade_oxstore_v10;
