-- 用户自定义 AI 服务商（BYOK）：一个用户可保存多条自定义服务商配置
CREATE TABLE user_ai_provider (
    id VARCHAR(36) NOT NULL,
    user_id VARCHAR(36) NOT NULL,
    name VARCHAR(64) NOT NULL,
    provider VARCHAR(32) NOT NULL DEFAULT 'custom',
    base_url VARCHAR(512) NOT NULL,
    model VARCHAR(128) NOT NULL,
    api_key_cipher TEXT NULL,
    api_key_last4 VARCHAR(8) NULL,
    temperature_milli INT NULL,
    max_output_tokens INT NULL,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (id),
    KEY idx_user_ai_provider_user (user_id),
    CONSTRAINT fk_user_ai_provider_user FOREIGN KEY (user_id)
        REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- user_ai_config 记录当前选中的自定义服务商 id（可空：表示用系统默认或旧版单条配置）
ALTER TABLE user_ai_config ADD COLUMN provider_id VARCHAR(36) NULL;
