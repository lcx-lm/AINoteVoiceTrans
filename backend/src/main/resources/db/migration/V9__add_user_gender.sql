-- 用户资料补充：性别
ALTER TABLE users
    ADD COLUMN gender VARCHAR(8) NULL AFTER college;
