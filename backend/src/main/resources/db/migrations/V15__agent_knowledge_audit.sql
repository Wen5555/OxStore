-- Agent+ merchant knowledge and chat audit (AG-017, PB-AG10/PB-AG11/PB-AG12). Apply after V14; safe to repeat.
-- Contract: agent-srs.md §4.8, agent-pseudocode.md 4.8, docs/iteration-agent/AG-017-021-知识库与审计交接.md.
-- DDL commits implicitly: stop writes and back up first, and on failure restore the backup instead of expecting an
-- automatic rollback.
--
-- Adds two tables; nothing existing is touched:
--   * agent_merchant_knowledge: the store's policy texts in five categories. Only published rows may be read by the
--     chat tools. version counts every change (optimistic locking), updated_at says when.
--   * agent_chat_audit_log: one row per handled question. It holds flags, timings and token counts only: no question,
--     no answer, no prompt, no key and no customer data. A blocked question never counts as a model call. source tells
--     platform traffic from the seller's sandbox; only a sandbox row may carry an injected fault.
DELIMITER //
DROP PROCEDURE IF EXISTS upgrade_oxstore_v15//
CREATE PROCEDURE upgrade_oxstore_v15()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.tables
      WHERE table_schema = DATABASE() AND table_name = 'phone_verification_code') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'V15 requires the complete V14 schema';
  END IF;

  CREATE TABLE IF NOT EXISTS agent_merchant_knowledge (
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

  CREATE TABLE IF NOT EXISTS agent_chat_audit_log (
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
END//
DELIMITER ;
CALL upgrade_oxstore_v15();
DROP PROCEDURE upgrade_oxstore_v15;
