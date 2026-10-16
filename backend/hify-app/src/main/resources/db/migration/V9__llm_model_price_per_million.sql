-- 模型单价口径统一：API / 页面按「元/百万 token」交互（与厂商报价单一致），
-- DB 始终存「元/token」（与 llm_call_log 价格快照同口径，成本计算无需改动）。
--
-- 存量行混了两种口径：有的按百万口径直填（2 / 8），有的已是元/token（0.000001）。
-- 只换算「≥1 元/token」的行——真实模型单价不可能达到 1 元/token（GPT-4 级输出约 0.2 元/token），
-- 达到的一定是旧界面按百万口径直填的值。该条件同时让脚本天然幂等：
-- 换算后的值 <1，重复执行不会二次换算。新部署的库本表为空，本脚本是空操作。
UPDATE llm_model
SET input_unit_price  = input_unit_price / 1000000,
    output_unit_price = output_unit_price / 1000000
WHERE deleted = 0
  AND (input_unit_price >= 1 OR output_unit_price >= 1);
