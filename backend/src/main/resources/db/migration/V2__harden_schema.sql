-- 清理旧任务中没有对应 lecture_refs 的记录，避免外键创建失败
DELETE j
FROM ai_jobs j
LEFT JOIN lecture_refs l
  ON l.user_id = j.user_id
 AND l.lecture_uid = j.lecture_uid
WHERE l.user_id IS NULL;

-- 收紧旧任务字段
UPDATE ai_jobs
SET client_request_id = CONCAT('legacy-', id)
WHERE client_request_id IS NULL OR client_request_id = '';

UPDATE ai_jobs
SET request_hash = SHA2(CONCAT(id, '|', config_snapshot), 256)
WHERE request_hash IS NULL;

ALTER TABLE ai_jobs
    MODIFY COLUMN client_request_id VARCHAR(128) NOT NULL,
    MODIFY COLUMN request_hash CHAR(64) NOT NULL,
DROP COLUMN asr_config_hash,
    DROP COLUMN llm_config_hash,
    DROP COLUMN pipeline_config_hash,
    DROP COLUMN is_latest,
    DROP COLUMN generation,
    ADD KEY idx_jobs_user_created (user_id, created_at),
    ADD CONSTRAINT fk_jobs_lecture
        FOREIGN KEY (user_id, lecture_uid)
        REFERENCES lecture_refs (user_id, lecture_uid)
        ON DELETE CASCADE;

ALTER TABLE refresh_tokens
    ADD KEY idx_refresh_expires (expires_at);

ALTER TABLE job_text_inputs
    ADD KEY idx_text_input_cleanup (purged_at, expires_at);

ALTER TABLE usage_events
    ADD KEY idx_usage_job (job_id);