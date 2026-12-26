-- 手机号验证码登录支持
ALTER TABLE users
    ADD COLUMN phone VARCHAR(32) NULL AFTER username,
    ADD UNIQUE KEY uk_users_phone (phone);
