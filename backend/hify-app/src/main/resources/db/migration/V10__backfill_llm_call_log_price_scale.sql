-- 一次性数据订正：V9 之前旧界面按「元/百万 token」口径直填进「元/token」列，
-- 2026-10-14 及之前的 llm_call_log 价格快照与成本虚高 10^6 倍。
--
-- 单价 ≥1 元/token 不可能真实存在（GPT-4 级输出约 0.2 元/token），命中即旧错数据；
-- 条件同时保证幂等：订正后 <1，重复执行是空操作。新建空库本脚本是空操作。
UPDATE llm_call_log
SET input_unit_price  = input_unit_price / 1000000,
    output_unit_price = output_unit_price / 1000000,
    total_cost        = total_cost / 1000000
WHERE input_unit_price >= 1 OR output_unit_price >= 1;

-- cost_usage_stat 由 llm_call_log 聚合而来，token 数没错、只有成本错，同步订正。
-- 之后 cost 预聚合的 upsert 重算会覆盖近期窗口，本脚本让历史日期立即正确。
UPDATE cost_usage_stat
SET total_cost = total_cost / 1000000
WHERE deleted = 0
  AND total_cost >= 1;
