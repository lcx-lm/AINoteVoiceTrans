-- 用户级 AI 模型配置（BYOK）：默认跟随系统配置，也可自定义 OpenAI 兼容服务商
CREATE TABLE user_ai_config (
    user_id VARCHAR(36) NOT NULL,
    mode VARCHAR(16) NOT NULL DEFAULT 'default',
    provider VARCHAR(32) NULL,
    base_url VARCHAR(512) NULL,
    model VARCHAR(128) NULL,
    api_key_cipher TEXT NULL,
    api_key_last4 VARCHAR(8) NULL,
    temperature_milli INT NULL,
    max_output_tokens INT NULL,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT fk_user_ai_config_user FOREIGN KEY (user_id)
        REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
