-- =============================================================================
-- LabGuard — MySQL 8+ Production Relational Schema
-- Matches Java domain models: SampleBatch, QcReading, AuditEntry
-- =============================================================================

CREATE DATABASE IF NOT EXISTS labguard
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE labguard;

-- -----------------------------------------------------------------------------
-- 1. Sample Batches
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS samples (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    sample_code     VARCHAR(64)     NOT NULL,
    batch_number    VARCHAR(64)     NOT NULL,
    sample_type     VARCHAR(128)    NOT NULL,
    status          ENUM(
                        'RECEIVED',
                        'IN_TESTING',
                        'PENDING_QA_REVIEW',
                        'APPROVED',
                        'REJECTED'
                    )               NOT NULL DEFAULT 'RECEIVED',
    created_at      TIMESTAMP(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      TIMESTAMP(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),

    PRIMARY KEY (id),
    UNIQUE KEY uk_samples_sample_code (sample_code),
    KEY idx_samples_batch_number (batch_number),
    KEY idx_samples_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- -----------------------------------------------------------------------------
-- 2. Quality Control (QC) Readings
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS qc_readings (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    sample_id       BIGINT UNSIGNED NOT NULL,
    test_name       VARCHAR(128)    NOT NULL,
    unit            VARCHAR(32)     NOT NULL,
    measured_value  DECIMAL(14, 4)  NOT NULL,
    min_spec        DECIMAL(14, 4)  NOT NULL,
    max_spec        DECIMAL(14, 4)  NOT NULL,
    spec_result     ENUM('PASS', 'OOS') NOT NULL,
    analyst_name    VARCHAR(100)    NOT NULL,
    recorded_at     TIMESTAMP(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),

    PRIMARY KEY (id),
    CONSTRAINT fk_qc_readings_sample
        FOREIGN KEY (sample_id) REFERENCES samples (id)
        ON DELETE RESTRICT
        ON UPDATE CASCADE,
    CONSTRAINT chk_qc_readings_spec_bounds
        CHECK (min_spec <= max_spec),
    KEY idx_qc_readings_sample_id (sample_id),
    KEY idx_qc_readings_spec_result (spec_result),
    KEY idx_qc_readings_recorded_at (recorded_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- -----------------------------------------------------------------------------
-- 3. Immutable Audit Logs (21 CFR Part 11 style traceability)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS audit_logs (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    event_timestamp TIMESTAMP(3)    NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    actor           VARCHAR(100)    NOT NULL,
    action          VARCHAR(64)     NOT NULL,
    sample_code     VARCHAR(64)     NOT NULL,
    old_value       VARCHAR(255)    NOT NULL DEFAULT '',
    new_value       VARCHAR(255)    NOT NULL DEFAULT '',
    reason          VARCHAR(512)    NOT NULL DEFAULT '',

    PRIMARY KEY (id),
    CONSTRAINT fk_audit_logs_sample_code
        FOREIGN KEY (sample_code) REFERENCES samples (sample_code)
        ON DELETE RESTRICT
        ON UPDATE CASCADE,
    KEY idx_audit_logs_sample_code_ts (sample_code, event_timestamp),
    KEY idx_audit_logs_action (action),
    KEY idx_audit_logs_event_timestamp (event_timestamp)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
