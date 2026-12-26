-- =========================================================
-- ClassNote 后端初始表结构（MySQL 8）
-- =========================================================

CREATE TABLE users (
                       id VARCHAR(36) NOT NULL,
                       username VARCHAR(128) NOT NULL,
                       password_hash VARCHAR(255) NOT NULL,
                       disabled TINYINT(1) NOT NULL DEFAULT 0,
                       daily_job_limit INT NOT NULL DEFAULT 50,
                       daily_generate_limit INT NOT NULL DEFAULT 300,
                       daily_token_limit BIGINT NOT NULL DEFAULT 500000,
                       created_at BIGINT NOT NULL,
                       PRIMARY KEY (id),
                       UNIQUE KEY uk_users_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE refresh_tokens (
                                id VARCHAR(36) NOT NULL,
                                user_id VARCHAR(36) NOT NULL,
                                token_hash VARCHAR(255) NOT NULL,
                                issued_at BIGINT NOT NULL,
                                expires_at BIGINT NOT NULL,
                                revoked_at BIGINT NULL,
                                replaced_by_id VARCHAR(36) NULL,
                                client_label VARCHAR(100) NULL,
                                PRIMARY KEY (id),
                                UNIQUE KEY uk_refresh_token_hash (token_hash),
                                KEY idx_refresh_user (user_id, expires_at),
                                CONSTRAINT fk_refresh_user FOREIGN KEY (user_id)
                                    REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE lecture_refs (
                              user_id VARCHAR(36) NOT NULL,
                              lecture_uid VARCHAR(36) NOT NULL,
                              delete_requested_at BIGINT NULL,
                              created_at BIGINT NOT NULL,
                              updated_at BIGINT NOT NULL,
                              PRIMARY KEY (user_id, lecture_uid),
                              CONSTRAINT fk_lecture_ref_user FOREIGN KEY (user_id)
                                  REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE audio_parts (
                             id VARCHAR(36) NOT NULL,
                             user_id VARCHAR(36) NOT NULL,
                             lecture_uid VARCHAR(36) NOT NULL,
                             audio_revision INT NOT NULL,
                             part_index INT NOT NULL,
                             expected_part_count INT NOT NULL,
                             sha256 CHAR(64) NOT NULL,
                             size_bytes BIGINT NOT NULL,
                             mime_type VARCHAR(100) NOT NULL,
                             start_ms BIGINT NOT NULL,
                             duration_ms BIGINT NOT NULL,
                             overlap_before_ms BIGINT NOT NULL DEFAULT 0,
                             storage_path VARCHAR(512) NOT NULL,
                             created_at BIGINT NOT NULL,
                             PRIMARY KEY (id),
                             UNIQUE KEY uk_audio_part (user_id, lecture_uid, audio_revision, part_index),
                             KEY idx_audio_parts_rev (user_id, lecture_uid, audio_revision, part_index),
                             CONSTRAINT fk_audio_lecture FOREIGN KEY (user_id, lecture_uid)
                                 REFERENCES lecture_refs(user_id, lecture_uid) ON DELETE CASCADE,
                             CONSTRAINT ck_audio_revision CHECK (audio_revision >= 1),
                             CONSTRAINT ck_audio_part_index CHECK (part_index >= 0 AND part_index < 96),
                             CONSTRAINT ck_audio_part_count CHECK (expected_part_count BETWEEN 1 AND 96),
                             CONSTRAINT ck_audio_part_less CHECK (part_index < expected_part_count),
                             CONSTRAINT ck_audio_size CHECK (size_bytes > 0),
                             CONSTRAINT ck_audio_start CHECK (start_ms >= 0),
                             CONSTRAINT ck_audio_duration CHECK (duration_ms > 0),
                             CONSTRAINT ck_audio_overlap CHECK (overlap_before_ms >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ai_jobs (
                         id VARCHAR(36) NOT NULL,
                         user_id VARCHAR(36) NOT NULL,
                         lecture_uid VARCHAR(36) NOT NULL,
                         job_type VARCHAR(32) NOT NULL,
                         audio_revision INT NULL,
                         audio_manifest_hash CHAR(64) NULL,
                         text_input_hash CHAR(64) NULL,
                         processing_config_hash CHAR(64) NOT NULL,
                         asr_config_hash CHAR(64) NULL,
                         llm_config_hash CHAR(64) NULL,
                         pipeline_config_hash CHAR(64) NULL,
                         config_snapshot LONGTEXT NOT NULL,
                         result_schema_version INT NOT NULL,
                         status VARCHAR(20) NOT NULL,
                         stage VARCHAR(20) NULL,
                         progress INT NOT NULL DEFAULT 0,
                         attempts INT NOT NULL DEFAULT 0,
                         max_attempts INT NOT NULL DEFAULT 3,
                         manual_retry_count INT NOT NULL DEFAULT 0,
                         generation INT NOT NULL DEFAULT 1,
                         is_latest TINYINT(1) NOT NULL DEFAULT 1,
                         not_before BIGINT NOT NULL DEFAULT 0,
                         client_request_id VARCHAR(128) NULL,
                         request_hash CHAR(64) NULL,
                         lease_owner VARCHAR(128) NULL,
                         lease_token VARCHAR(128) NULL,
                         lease_expires_at BIGINT NULL,
                         heartbeat_at BIGINT NULL,
                         cancel_requested TINYINT(1) NOT NULL DEFAULT 0,
                         cancel_requested_at BIGINT NULL,
                         fail_stage VARCHAR(32) NULL,
                         fail_message TEXT NULL,
                         error_code VARCHAR(64) NULL,
                         result_hash CHAR(64) NULL,
                         result_available TINYINT(1) NOT NULL DEFAULT 0,
                         created_at BIGINT NOT NULL,
                         updated_at BIGINT NOT NULL,
                         started_at BIGINT NULL,
                         finished_at BIGINT NULL,
                         acked_at BIGINT NULL,
                         result_expires_at BIGINT NULL,
                         audio_purge_at BIGINT NULL,
                         PRIMARY KEY (id),
                         UNIQUE KEY ux_jobs_client_request (user_id, client_request_id),
                         KEY idx_jobs_claim (status, not_before, lease_expires_at),
                         KEY idx_jobs_lecture (user_id, lecture_uid, created_at),
                         KEY idx_jobs_audio_rev (user_id, lecture_uid, audio_revision),
                         KEY idx_jobs_identity_latest (
        user_id, lecture_uid, job_type,
        audio_revision, audio_manifest_hash,
        text_input_hash, processing_config_hash
    ),
                         CONSTRAINT fk_jobs_user FOREIGN KEY (user_id)
                             REFERENCES users(id) ON DELETE CASCADE,
                         CONSTRAINT ck_jobs_type CHECK (job_type IN ('LECTURE_PROCESS', 'TEXT_SUMMARY')),
                         CONSTRAINT ck_jobs_status CHECK (status IN ('QUEUED', 'RUNNING', 'DONE', 'FAILED', 'CANCELED')),
                         CONSTRAINT ck_jobs_stage CHECK (
                             stage IS NULL OR stage IN ('TRANSCRIBING', 'SUMMARIZING', 'FINALIZING', 'GENERATING')
                             ),
                         CONSTRAINT ck_jobs_progress CHECK (progress BETWEEN 0 AND 100),
                         CONSTRAINT ck_jobs_payload CHECK (
                             (job_type = 'LECTURE_PROCESS' AND audio_revision IS NOT NULL
                                 AND audio_manifest_hash IS NOT NULL AND text_input_hash IS NULL)
                                 OR
                             (job_type = 'TEXT_SUMMARY' AND audio_revision IS NULL
                                 AND audio_manifest_hash IS NULL AND text_input_hash IS NOT NULL)
                             )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE job_checkpoints (
                                 job_id VARCHAR(36) NOT NULL,
                                 checkpoint_key VARCHAR(128) NOT NULL,
                                 payload LONGTEXT NOT NULL,
                                 created_at BIGINT NOT NULL,
                                 updated_at BIGINT NOT NULL,
                                 PRIMARY KEY (job_id, checkpoint_key),
                                 CONSTRAINT fk_checkpoint_job FOREIGN KEY (job_id)
                                     REFERENCES ai_jobs(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE job_results (
                             job_id VARCHAR(36) NOT NULL,
                             result_schema_version INT NOT NULL,
                             result_json LONGTEXT NOT NULL,
                             result_hash CHAR(64) NOT NULL,
                             created_at BIGINT NOT NULL,
                             ack_client_time BIGINT NULL,
                             purged_at BIGINT NULL,
                             PRIMARY KEY (job_id),
                             CONSTRAINT fk_result_job FOREIGN KEY (job_id)
                                 REFERENCES ai_jobs(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE job_text_inputs (
                                 job_id VARCHAR(36) NOT NULL,
                                 text_content LONGTEXT NOT NULL,
                                 char_count INT NOT NULL,
                                 sha256 CHAR(64) NOT NULL,
                                 created_at BIGINT NOT NULL,
                                 expires_at BIGINT NOT NULL,
                                 purged_at BIGINT NULL,
                                 PRIMARY KEY (job_id),
                                 CONSTRAINT fk_text_input_job FOREIGN KEY (job_id)
                                     REFERENCES ai_jobs(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE usage_events (
                              id VARCHAR(36) NOT NULL,
                              user_id VARCHAR(36) NOT NULL,
                              source VARCHAR(20) NOT NULL,
                              job_id VARCHAR(36) NULL,
                              task_type VARCHAR(64) NOT NULL,
                              provider VARCHAR(64) NULL,
                              model VARCHAR(128) NULL,
                              prompt_version VARCHAR(64) NULL,
                              status VARCHAR(16) NOT NULL,
                              error_code VARCHAR(64) NULL,
                              input_tokens INT NULL,
                              output_tokens INT NULL,
                              total_tokens INT NULL,
                              char_count INT NULL,
                              latency_ms INT NULL,
                              created_at BIGINT NOT NULL,
                              PRIMARY KEY (id),
                              KEY idx_usage_user_time (user_id, created_at),
                              KEY idx_usage_user_task_time (user_id, task_type, created_at),
                              CONSTRAINT fk_usage_user FOREIGN KEY (user_id)
                                  REFERENCES users(id) ON DELETE CASCADE,
                              CONSTRAINT ck_usage_source CHECK (source IN ('generate', 'job')),
                              CONSTRAINT ck_usage_status CHECK (status IN ('ok', 'error'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;