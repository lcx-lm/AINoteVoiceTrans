-- 用户资料补充：真实姓名、手机号（用于忘记密码时核对身份）
ALTER TABLE users
    ADD COLUMN real_name VARCHAR(64) NULL AFTER username,
    ADD COLUMN phone VARCHAR(32) NULL AFTER real_name;
