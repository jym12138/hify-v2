-- =============================================================================
-- hify V11：工作流型应用（app_type = WORKFLOW）的绑定字段
--
-- 启用 V1 里就预留的 sys_app.app_type（'CHAT' / 'WORKFLOW'），并给「一个应用绑一个工作流」
-- 补上绑定列；chat_message 记下该条回答对应的运行实例，供「运行详情」跳转。
--
-- 为什么加 wf_definition_id 而不是复用 wf_definition.app_id：那边一个定义一行 app_id，不是唯一键，
-- 无法表达「这个应用绑的是哪一个定义」，取出来的定义也可能有多个。绑定关系放在应用侧才精确。
--
-- 弱关联，与 sys_app.model_id / sys_app.kb_ids 同口径：
--   * 不建外键——工作流定义可被删除，删了不该把应用一起拦住；
--   * 不建索引——该列只随主键取应用时被带出，从不出现在 WHERE 里；
--   * 不做服务端存在性/发布状态校验——system → workflow 不在允许的依赖方向里
--     （CLAUDE.md 依赖图），而且能解开「先建应用还是先建工作流」的顺序死结。
--     存在性与「只有已发布可跑」在对话入口校验（hify-module-chat 的 WorkflowChatResolver）。
-- =============================================================================

ALTER TABLE sys_app ADD COLUMN IF NOT EXISTS wf_definition_id bigint;
COMMENT ON COLUMN sys_app.wf_definition_id IS '绑定的工作流定义 id（wf_definition.id，弱关联不校验；仅 app_type=WORKFLOW 时有意义）';

-- 工作流型应用的回答对应的运行实例 id（wf_instance.id），前端据此打开「运行详情」抽屉。
-- 对话型应用为 NULL。弱关联：实例表只增不删，但重装/清理历史实例后这里可能指向不存在的行，
-- 前端加载失败按「详情不可用」处理即可，故不建外键。
ALTER TABLE chat_message ADD COLUMN IF NOT EXISTS wf_instance_id bigint;
COMMENT ON COLUMN chat_message.wf_instance_id IS '工作流型应用的回答对应的运行实例 id（wf_instance.id，弱关联；对话型应用为 NULL）';
