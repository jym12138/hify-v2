# 数据库规范（性能 + 设计）

> 适用范围：`backend/` 下所有模块的建表、索引、SQL 编写。
> 约束前提（与 CLAUDE.md 一致）：PostgreSQL + pgvector、MyBatis-Plus（`mybatis-plus-spring-boot3-starter`）、单机单应用（10-20 人，承载量冗余 100 倍）、单空间。
> 本文档覆盖五个主题：通用字段约定、索引设计原则、大表预判与应对、分页查询注意事项、数据库设计规范（第 6 节）。凡与 `docs/code-organization.md` 第 4 节冲突，以本文档为准（本文档更细）。

---

## 1. 通用字段约定

### 1.1 必备字段（每张业务表都必须有）

来自 `BaseEntity`（`com.hify.common.domain.BaseEntity`），已定：

| 字段 | 类型 | 约定 |
|---|---|---|
| `id` | `bigint` | 主键，雪花 `ASSIGN_ID`（不用自增/序列），无业务含义 |
| `create_time` | `timestamp` | 插入时 `MetaObjectHandler` 自动填充 |
| `update_time` | `timestamp` | 插入/更新时自动填充 |
| `deleted` | `smallint` | `0` 未删 `1` 已删，`@TableLogic` |

补充约定：

| 字段 | 类型 | 约定 |
|---|---|---|
| `create_by` / `update_by` | `bigint` | 审计人（建议加，登录后可填 `sys_user.id`） |

### 1.2 字段类型映射（唯一权威，不得擅自换）

| 业务语义 | PostgreSQL 类型 | 说明 |
|---|---|---|
| 主键 / 外键引用 | `bigint` | 雪花 ID |
| 逻辑删除 | `smallint` | 0/1 |
| 时间 | `timestamp` | 映射 `LocalDateTime`，应用层统一东八区；单机单时区够用，若未来多时区部署再改 `timestamptz` |
| 金额 / 价格 / 单价 | `numeric(12,6)` | **禁止 `float`/`double`**（`llm_call_log` 价格快照、`cost_*` 涉及钱） |
| 金额合计 | `numeric(16,6)` | 聚合后的总额 |
| token 计数 | `bigint` | prompt/completion tokens（`int` 上限 21 亿，稳妥用 `bigint`） |
| 计数 / 数量 | `integer` | 一般计数够用 |
| 状态 / 枚举 | `varchar(32)` | 存枚举 `name()` 字符串（code-organization 已定），不存数字 |
| 布尔 | `boolean` | 非逻辑删除的布尔字段 |
| 短文本 | `varchar(n)` | 明确有长度上限的（名称、类型、URL） |
| 长文本 / 大字段 | `text` | 内容、prompt、错误信息、`embedding` 原文 |
| 向量 | `vector(dim)` | pgvector，维度随 embedding 模型 |
| JSON | `jsonb` | `wf_definition.graph_json`、`wf_instance.input_json/output_json`、节点 `config` |

### 1.3 字段级硬规则

1. **金额必须 `numeric`**：价格快照、成本统计一律 `numeric`，任何地方不得用 `float`/`double` 表示钱。
2. **字段名 snake_case**：数据库列全小写下划线，MyBatis-Plus 开启 `map-underscore-to-camel-case`，实体驼峰自动映射。
3. **非空约束**：业务必填字段加 `NOT NULL`；有默认值的写默认值（如 `deleted` default 0、`status` default 'PENDING'）。
4. **不建物理外键**：跨表关联靠「字段 + 索引 + 应用层保证一致性」；跨模块本就是弱关联（`sys_app.model_id` 字符串）。理由：物理外键拖慢写入、阻碍大表归档/分区、跨模块无法使用。**唯一性必须用数据库唯一约束/唯一索引兜底**，不靠应用判断。
5. **大字段不进 `BaseEntity` 之外的公共查询**：`kb_segment.embedding`、`kb_segment.content`、消息体、prompt 等大字段，列表/详情接口按需单独取，禁止 `SELECT *` 带出（见 4.1）。

---

## 2. 索引设计原则

### 2.1 必须建索引的场景

| 场景 | 说明 |
|---|---|
| 主键 | 默认 B-tree 唯一索引（雪花 `bigint`） |
| 唯一约束字段 | 唯一索引兜底（如 `sys_user.username`、`sys_app.app_code`） |
| 外键关联字段 | PG **不会**为外键自动建索引，所有关联查询列手动建（如 `kb_segment.document_id`、`chat_message.conversation_id`、`wf_node_exec.instance_id`） |
| 查询条件列 | 高频 `WHERE` 等值/范围列 |
| 排序字段 | `ORDER BY` 列建索引（常与时间列组合） |

### 2.2 联合索引列顺序（最左前缀）

- **等值条件列在前，范围/排序列在后**。
- 例：查「某会话下按时间倒序的消息」→ 建 `(conversation_id, create_time)`，不要反过来。
- 联合索引列数控制 3~5 列以内，避免索引过宽。

### 2.3 逻辑删除表的索引写法（项目特有，重点）

所有查询都被 MyBatis-Plus 自动追加 `deleted = 0`，所以**索引必须覆盖 deleted 过滤**，二选一：

1. **部分索引（推荐）**——只索引未删除行，体积更小：

```sql
CREATE INDEX idx_kb_document_kb ON kb_document (kb_id) WHERE deleted = 0;
```

2. 联合索引把 `deleted` 放最后：`(kb_id, deleted)`。

> `kb_segment` 的向量索引已用此写法（见 `docs/tech-solutions.md` 3.6）。

### 2.4 覆盖索引（减少回表）

高频点查且只取少数列时，用 `INCLUDE` 把查询列带上，避免回表：

```sql
CREATE INDEX idx_chat_msg_cover ON chat_message (conversation_id, create_time)
    INCLUDE (role, content) WHERE deleted = 0;
```

（`INCLUDE` 列不进索引排序，适合只读列；`content` 等大字段**不要** INCLUDE。）

### 2.5 pgvector 索引

- 统一 **HNSW**（查询快）+ `vector_cosine_ops`；文档量增大且内存敏感时再考虑 IVFFlat。
- `embedding` 列**只建向量索引**，不建普通 B-tree；检索 SQL 已定 `ORDER BY embedding <=> :vec LIMIT k`。

### 2.6 禁止 / 避免

| 反模式 | 后果 | 替代 |
|---|---|---|
| 对索引列套函数/运算：`WHERE DATE(create_time)=?`、`WHERE deleted+1=1` | 索引失效 | 改写为范围：`create_time >= ? AND create_time < ?` |
| 前导 `%` 的 LIKE：`LIKE '%关键字%'` | 无法走 B-tree | 确需模糊搜索用 `pg_trgm` + GIN（P1 混合检索/关键字场景） |
| 冗余索引：已有 `(a,b)` 再建 `(a)` | 浪费写放大 | 删 `(a)` |
| 低基数列单独建索引（状态、枚举） | 选择性差，优化器不选 | 可做联合索引前导，不单独建 |
| 频繁更新列建索引 | 写放大 | 不建或评估收益 |
| 大字段建 B-tree（`text` 全文、`embedding`） | 无意义且庞大 | 用 `pg_trgm` GIN / 向量索引 |

### 2.7 索引数量控制

- **读多写少**（配置类表：`sys_*`、`llm_provider`、`llm_model`、`wf_definition`）：索引可适当多。
- **写多读少**（日志类表：`llm_call_log`、`audit_*`、`wf_node_exec`）：只建查询必需的少量索引，避免写放大。
- 上线前用 `EXPLAIN (ANALYZE, BUFFERS)` 验证关键 SQL 走索引。

---

## 3. 大表预判与应对

### 3.1 会变大、且持续增长的表（按增长速度排）

| 表 | 增长来源 | 性质 |
|---|---|---|
| `llm_call_log` | 每次模型调用一条 | 只增，最高频 |
| `audit_operation_log` / `audit_login_log` | 每次操作/登录一条 | 只增 |
| `wf_node_exec` | 每次运行 × 节点数 | 只增 |
| `chat_message` | 每次对话累积 | 只增 |
| `kb_segment` | 文档数 × 分段数 | 增为主，文档删除时逻辑删 |

### 3.2 应对策略

1. **只增日志表「不更新、不逻辑删除」**：`llm_call_log`、`audit_*` 写入后不再 `UPDATE`、不做 `@TableLogic` 逻辑删除，直接物理删除/归档（逻辑删除对只增表没有意义，还拖累索引）。

   > **`wf_node_exec` 是例外，且必须写清**：它虽然也是「只增不删」的增长型表，但节点执行记录有**一次状态跃迁**——`INSERT(RUNNING)` 记下开始时间，跑完再 `UPDATE` 一次写终态（status / input_json / output_json / error_msg / end_time）。不做这次 UPDATE 就无法表达「节点正在跑」这个中间态，SSE 与画布染色也就没了依据。
   >
   > 所以它的口径是「**行只增，行内允许一次终态跃迁**」：INSERT 一次、UPDATE 最多一次，之后不再改动、不逻辑删除。同样地，`wf_node_exec` **不继承 `BaseEntity`**（没有 update_by / update_time / deleted 这些无意义的列，实体只留 `id` + `create_time`）。
2. **按时间分区（PostgreSQL 原生 RANGE 分区）**：对 `llm_call_log`、`audit_operation_log` 按月分区，查询强制带时间范围，只扫相关分区：

```sql
CREATE TABLE llm_call_log (..., create_time timestamp NOT NULL)
PARTITION BY RANGE (create_time);
```

3. **保留策略（retention）**：`llm_call_log`、`audit_*` 保留 N 个月（如 6 个月），超期归档到历史表或直接物理清理；策略做成定时任务。
4. **预聚合，不扫明细**：`cost_usage_stat` 按天/小时预聚合 `llm_call_log`，成本查询永远走聚合表，不实时扫明细（符合 `cost → llm` 单向）。
   - **重建走 upsert，不要 delete + insert**：`INSERT ... ON CONFLICT (stat_date, app_id, model_id) DO UPDATE`，天然幂等、可并发；delete + insert 有「已删未插」窗口且并发时撞唯一键。
   - **`uk_cost_usage_stat` 没有 `deleted = 0` 谓词**（唯一键列不能带部分条件），逻辑删掉的行会一直占着唯一键。所以 upsert 的 `DO UPDATE` 里要显式 `deleted = 0`（误删后重算能自愈），且**所有原生 XML 查 `cost_usage_stat` 都要手写 `deleted = 0`**——原生 SQL 不会被自动追加逻辑删条件，漏了会让 `idx_cost_usage_stat_date` 部分索引失效并把逻辑删的行算进统计。**不要用 `remove()` 清表**（`@TableLogic` 会改写成 `UPDATE ... SET deleted = 1`）。
   - 聚合窗口起点取「聚合表已有数据的最后一天 − 重叠天数」而非写死 `today - N`，否则停机期间的空档会永久缺失；详见 `tech-solutions.md` §4.2。
5. **日志查询单表 + 限时间范围**：日志类查询禁止与业务大表 JOIN、禁止不带时间范围的查询。
6. **在线 DDL**：`ADD COLUMN` 带默认值（PG 11+ 常量默认值秒级）；避免对已大表改列类型（会重写整表），确需改走「新列 + 回填 + 切换」。
7. **监控**：定期看表大小、索引膨胀（bloat）、慢查询日志（`log_min_duration_statement`），Actuator + 结构化日志已带 `trace_id`，慢 SQL 能关联到调用链。

---

## 4. 分页查询注意事项

### 4.1 列表查询禁止带出大字段

- 列表接口用 `PageResult<XxxVO>`，VO 只含列表展示所需列；**禁止 `SELECT *`**。
- 典型大字段：`kb_segment.content`、`kb_segment.embedding`、`chat_message.content`、prompt、`wf_definition.graph_json`、`input_json/output_json` —— 列表一律不取，详情接口单独取。

### 4.2 深分页问题

- 约定：`page` 从 1 起，`pageSize` 默认 20、上限 100（code-organization 已定）。
- **大 `offset` 深分页会越来越慢**（要扫过前 offset 行再丢）。规则：**超过一定深度（如 offset > 1000）禁用 offset 分页，改用 keyset 分页**：

```sql
-- 上一页最后一条 id 作为游标
SELECT ... FROM chat_message
WHERE conversation_id = ? AND id < :lastId AND deleted = 0
ORDER BY id DESC LIMIT 20;
```

- 前端「加载更多 / 滚动加载」场景优先 keyset 分页。

### 4.3 count(*) 优化

- 大表 `count(*)` 慢（尤其带 `deleted=0` 过滤）。规则：
  - 能确定「是否还有下一页」时，只查 `LIMIT pageSize+1` 判断，不查总数；
  - 确需总数的大表，用估算 count（`pg_class.reltuples`）或缓存 total；
  - 小表（`sys_*`、`llm_provider` 等）可直接 `count(*)`。

### 4.4 排序与过滤

- 分页必须带 `ORDER BY`（否则结果无序、分页不稳定）。
- 排序列建索引；时间范围过滤用「半开区间」写法（`>= ? AND < ?`），避免函数包裹导致索引失效（见 2.6）。

---

## 5. 自查清单（写 SQL / 建表前过一遍）

1. [ ] 表是否带 `BaseEntity` 4 字段（+ 建议的 `create_by`/`update_by`）？
2. [ ] 金额字段是否用 `numeric`？
3. [ ] 状态/枚举是否存 `name()` 字符串、`varchar`？
4. [ ] 关联查询列是否建了索引（PG 不自动建）？
5. [ ] 逻辑删除表索引是否带 `deleted=0`（部分索引）？
6. [ ] 联合索引列顺序：等值在前、范围/排序在后？
7. [ ] 是否对索引列套了函数/运算？
8. [ ] 列表 SQL 是否避免了 `SELECT *` 与大字段？
9. [ ] 深分页是否改用 keyset 分页？
10. [ ] 日志类表查询是否带时间范围、单表查询？
11. [ ] 新表是否预判了大表，决定是否需要分区/归档/预聚合？

---

## 6. 数据库设计规范（业界 PG 设计规范补充）

> 本节补「设计/建模」层面的硬规则，与上文「性能」规范并列。第 1~5 节已定的不重复；冲突时以更具体的一条为准。

### 6.1 命名规范

| 对象 | 规则 | 示例 |
|---|---|---|
| 表名 | `{前缀}{实体蛇形}`，全小写下划线、单数（已定 code-organization §0） | `kb_document` |
| 列名 | snake_case 全小写下划线 | `document_id` |
| 主键约束 | `pk_{表名}` | `pk_kb_document` |
| 唯一约束/唯一索引 | `uk_{表名}_{列}`（列名可缩写） | `uk_sys_user_username` |
| 普通索引 | `idx_{表名}_{列1}_{列2}`（列名可缩写、等值列在前） | `idx_kb_document_kb_id` |
| CHECK 约束 | `ck_{表名}_{列}` | `ck_kb_document_status` |

- 表名/列名**禁止与 PG 保留字同名**（如 `user`、`order`、`group`、`limit`）；本项目带前缀/后缀（`sys_user`）不受影响，不要靠加引号逃生。

### 6.2 表设计

1. **主键统一雪花 `bigint`**（已定 1.1），禁止 `serial`/`identity` 自增，禁止业务字段做物理主键。
2. **不建物理外键**（已定 1.3.4），跨表一致靠「字段 + 索引 + 应用层」；唯一性靠唯一约束/唯一索引兜底。
3. **表与字段必须有注释**：migration SQL 里写 `COMMENT ON TABLE` / `COMMENT ON COLUMN`，禁止裸表裸字段。
4. **结构变更只走版本化 SQL 脚本**（推荐 Flyway/Liquibase，选型开工时定）：禁止手工改库、禁止 MyBatis-Plus 自动 DDL 更新生产结构。
5. 单表列数过多（>50）时考虑垂直拆分，不要无限堆列。

### 6.3 字段设计

| 场景 | 规则 |
|---|---|
| 有明确长度上限 | `varchar(n)` |
| 长文本 / 无上限 | `text`（PG 中 `text` 与 `varchar` 无性能差异，不必为「省」用 varchar） |
| 定长字符串 | **禁用 `char(n)`**（空格填充、易踩坑） |
| 金额 | `numeric`（已定 1.2），**禁用 PG `money` 类型**（精度/舍入/货币符号问题） |
| JSON | `jsonb`（可索引、去重键、查询快），**禁用 `json`** |
| 布尔 | `boolean`，禁止用 `char(1)`/`smallint` 表布尔（逻辑删除 `deleted` 除外） |
| 状态 / 枚举 | `varchar(32)` 存 `name()`（已定 1.2） |
| 时间 | `timestamp`（已定 1.2），禁止用 `varchar` 存时间 |

- **枚举兜底**：状态列加 `CHECK (status IN (...))`，与业务枚举双保险。

### 6.4 事务与写入

1. **事务尽量短**：禁止在事务内做远程调用、LLM 调用、SSE 等待、文件 IO（长事务持锁阻塞其他写）。
2. **批量写入用批量方式**：`saveBatch` 或单条多行 `INSERT`；禁止循环单条 insert/update。
3. **大批量分批提交**：上千行分批（每批约 500~1000 行），单个事务不无限膨胀。
4. **隔离级别默认 READ COMMITTED**，不改全局；需要更高隔离的场景（预算扣减、乐观/悲观锁）局部处理并注释原因。
5. **多行更新顺序一致**：多事务更新同一批行时按相同顺序（如按 id），避免行锁死锁。

### 6.5 PG 运维与防膨胀

1. 业务代码**禁止手写 `VACUUM`/`ANALYZE`**，依赖 PG autovacuum；运维侧监控表大小与索引 bloat（见 3.2）。
2. 大表 DDL 遵循在线变更原则（`ADD COLUMN` 带常量默认值、避免改列类型，见 3.2 在线 DDL）。
3. `DROP TABLE`/`TRUNCATE` 生产执行前必须备份并二次确认。
4. 数据库连接及时归还，禁止在连接上做长时同步等待。
