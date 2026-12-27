-- 用户资料：学号与学院（登录页填写；老账号允许为空）
ALTER TABLE users
    ADD COLUMN student_id VARCHAR(32) NULL AFTER username,
    ADD COLUMN college VARCHAR(64) NULL AFTER student_id;
