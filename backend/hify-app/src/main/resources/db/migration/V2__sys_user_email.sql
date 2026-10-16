-- =============================================================================
-- hify V2：用户表补充 email 列，并统一角色取值说明为 VIEWER
--
-- 背景：前端用户管理契约（hify-web/src/api/system/user.ts）包含 email 字段与
-- VIEWER 角色，V1 建表时遗漏 email 列、角色注释写成 READONLY。本迁移补齐并修正注释，
-- status 列（ENABLED/DISABLED）保持不变，与前端 enabled 布尔的映射在 service 层完成。
-- =============================================================================

ALTER TABLE sys_user ADD COLUMN IF NOT EXISTS email varchar(256);
COMMENT ON COLUMN sys_user.email IS '邮箱（选填）';
COMMENT ON COLUMN sys_user.role  IS '角色：ADMIN/MEMBER/VIEWER';
