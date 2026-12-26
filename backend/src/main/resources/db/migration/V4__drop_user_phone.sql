-- 撤销短信验证码登录，移除 users.phone 字段
ALTER TABLE users
    DROP INDEX uk_users_phone,
    DROP COLUMN phone;
