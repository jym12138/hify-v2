-- V5：sys_app.app_code 唯一性改为「未删除范围内唯一」（部分索引）
-- 背景：V1 建的表级 UNIQUE 约束在逻辑删后仍占用唯一性，导致删除应用后无法重建同编码应用。
-- MyBatis-Plus 逻辑删（deleted=0 过滤）+ 部分唯一索引语义一致：同一 app_code 仅允许一条未删除记录。

ALTER TABLE sys_app DROP CONSTRAINT IF EXISTS uk_sys_app_app_code;

CREATE UNIQUE INDEX IF NOT EXISTS uk_sys_app_app_code_active
    ON sys_app (app_code) WHERE deleted = 0;

COMMENT ON INDEX uk_sys_app_app_code_active IS '应用编码唯一索引（仅未删除记录）';
