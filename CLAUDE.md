# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目概况

**hify** —— 面向公司内部部门（10-20 人）的 LLM 应用平台，定位「Dify 简化版」：可视化编排 + RAG 知识库问答 + 模型接入，不是通用 SaaS 平台。

**当前状态**：规划阶段完成，Maven 多模块骨架已搭建（`backend/` 下 10 个子模块的 pom + 目录结构，无 Java 代码）。仓库仍非 git（开工前需 `git init`）。本文档记录已敲定的架构决策，写代码以此为准。

## 技术栈（唯一权威清单，不要擅自更换）

| 层 | 选型 |
|---|---|
| 后端 | Spring Boot 3.x + JDK 21、MyBatis-Plus（用 `mybatis-plus-spring-boot3-starter`）、sa-token（鉴权）、LLM 外部 API（OpenAI 兼容协议）、Apache Commons、Lombok |
| 前端 | Vue3 + TypeScript + **shadcn-vue（Reka UI）+ Tailwind CSS v4**；工作流画布用 LogicFlow |
| 数据库 | PostgreSQL + **pgvector 扩展**（向量检索内置，不单独部署向量库） |
| 缓存 | Redis（会话、对话历史、SSE 状态、限流） |
| 监控 | Spring Boot Actuator + 结构化 JSON 日志 + 每次调用贯穿全链路的 `trace_id` |
| 文档解析 | Apache POI（docx）、PDFBox（pdf）、flexmark（Markdown） |
| 分段 chunking | 自写策略（按段落 + 重叠窗口），不引重框架 |
| Embedding | 先用外部 API（OpenAI 兼容 embedding），后续可换本地 `bge-m3`（Ollama/Xinference） |
| 文件存储 | 首版本地磁盘（映射 volume），不上 MinIO |
| 异步任务 | Spring `@Async` + 线程池 + DB 状态表（处理中/成功/失败），不上 MQ |

## 架构原则（不可违背，除非用户明确改）

1. **单机单应用**：不拆微服务、不上 MQ/K8s/WebFlux。承载量超过需求 100 倍。
2. **LLM 流式输出用 SSE**：后端 `SseEmitter`（Servlet 3.1 async，不占 Tomcat 线程池），不用 WebFlux。
3. **向量检索用 pgvector 原生 SQL**：`ORDER BY embedding <=> '[...]' LIMIT k`，不引重型向量库。
4. **模型层只做 OpenAI 兼容协议**：一个适配器覆盖 DeepSeek/通义/Moonshot/内部网关，不做 Dify 式数百个 Provider。
5. **权限从简**：单空间 + 简单角色（管理员/成员/只读），不做多租户/复杂 RBAC/计费配额/多环境隔离。

## 代码组织（多模块划分）

单 Maven 多模块后端 + 独立前端工程，部署时打成一个 jar（单应用，不拆微服务）。

### 目录结构

```
hify-v2/
├── backend/                       # 后端 Maven 多模块父工程（聚合，单应用）
│   ├── pom.xml                    # 父 POM：依赖版本管理 + 模块聚合
│   ├── hify-common/               # 通用基础（无业务）
│   ├── hify-framework/            # 框架/基础设施（无业务）
│   ├── hify-app/                  # 启动/装配模块（不放业务代码）
│   ├── hify-module-system/        # 系统管理
│   ├── hify-module-llm/           # 模型接入
│   ├── hify-module-knowledge/     # 知识库 RAG
│   ├── hify-module-mcp/           # MCP 工具接入（MCP 客户端）
│   ├── hify-module-workflow/      # 工作流编排引擎
│   ├── hify-module-chat/          # 对话
│   ├── hify-module-cost/          # 成本/用量
│   └── hify-module-audit/         # 审计日志
├── hify-web/                      # 前端 Vue3 + TS + shadcn-vue + Tailwind v4 + LogicFlow
└── docs/                          # 设计/接口文档
```

P1/P2 功能（企业 IM/SSO、标注评测、模板市场）暂不建模块，做到时再新增：`hify-module-integration`、`hify-module-evaluation`、`hify-module-template`。

### 模块职责（模块 → 功能）

| 模块 | 类型 | 对应功能 |
|---|---|---|
| hify-common | 通用 | Result 统一返回、BizException、常量/枚举、通用工具（时间/JSON/分页） |
| hify-framework | 框架 | sa-token 鉴权、MyBatis-Plus、Redis、@Async 线程池、trace_id + 结构化 JSON 日志、全局异常、SSE 封装、文件存储抽象 |
| hify-app | 启动/装配 | 启动类、application.yml、WebMvc 装配、接口文档；不含业务 Controller |
| hify-module-system | 业务 | 登录、用户/角色、应用管理（对话型 / 工作流型）、API Key |
| hify-module-llm | 业务 | OpenAI 兼容适配器（DeepSeek/通义/Moonshot/内部网关）、SSE 流式透传、embedding、llm_call_log |
| hify-module-knowledge | 业务 | 文档解析（POI/PDFBox/flexmark）、chunking（段落+重叠窗口）、pgvector 检索、引用溯源、文档级权限（P1） |
| hify-module-mcp | 业务 | MCP 客户端（自研轻量 JSON-RPC，仅远程 HTTP 传输）：服务器接入/认证/工具清单同步、工具调用；不做 MCP 服务端与 stdio |
| hify-module-workflow | 业务 | DAG 执行引擎 + 节点（开始/结束、LLM、知识检索、条件分支、变量聚合、HTTP、MCP 工具、代码执行） |
| hify-module-chat | 业务 | 会话管理、对话历史（Redis）、RAG 编排（检索→拼 prompt→流式）、引用溯源 |
| hify-module-cost | 业务 | 用量/成本统计、预算审批（P2） |
| hify-module-audit | 业务 | 操作审计（@Log AOP）、登录日志 |

### 模块内包结构

Controller 随模块下沉，各业务模块统一包结构：`controller / service / mapper / domain / dto / enums`。

### 依赖关系（必须无环）

层级：`common ← framework ← 叶子业务 ← 组合业务 ← app`，业务间只允许「组合模块依赖叶子模块」的单向向下方向。

- framework → common
- system / audit / llm → framework
- knowledge / cost → llm
- mcp → framework（叶子业务；对外只有 `McpToolService` 一个契约，不反向依赖任何业务模块）
- chat → llm + knowledge + system + workflow（chat 是组合模块：对话型走 llm+knowledge，工作流型走 workflow）
- workflow → llm + knowledge + mcp（**不依赖 chat**，故 chat → workflow 无环）
- app → 全部（app 只做启动装配，任何模块不得反向依赖 app）

**消除环的两个约定（不可违背）**：
1. **llm 不依赖 cost**：调用当下把价格快照写入 `llm_call_log`，cost 只读该表聚合，依赖仅为单向 `cost → llm`；预算检查（P2）放 chat/workflow 层，不进 llm 调用链。
2. **system 与 llm 不双向**：应用实体只存 `model_id` 字符串，不跨模块调用；如需服务端校验仅允许 `system → llm` 单向。

**编码规范（AI 可执行）**：分层职责边界、命名规范、跨模块调用规则、MyBatis-Plus 约定、完整骨架示例、通用 Java 规范（命名/异常/日志/并发，见 §9），见 [`docs/code-organization.md`](docs/code-organization.md)；数据库规范（建表/索引/SQL/设计，含 pgvector），见 [`docs/db-standards.md`](docs/db-standards.md)。**写任何代码前必须先读并遵守这两个文件。**

## 功能范围界定

**砍掉（Dify 有，本项目不做）**：插件市场、多租户/复杂 RBAC、计费配额、多环境隔离、多种向量库可插拔、自带站点托管、多 Agent 协作、代码补全类应用。

**需补充（Dify 弱、内部刚需）**：知识库**文档级权限隔离**、SSO/企业 IM 集成（sa-token justauth）、审计日志、敏感信息过滤、用量预算、轻量评测、内部模板共享。

## 三个技术难点（优先投入精力）

1. **LLM 流式输出（SSE）**：把外部 LLM 的 token 流实时透传到前端。
2. **工作流编排引擎**：前端 DAG 画布（LogicFlow）→ 后端 DAG 执行引擎（节点调度、变量作用域、条件分支、循环、节点间数据传递）。
3. **RAG 质量**：分段策略、检索参数（Top-K/阈值）、引用溯源。

> 三个难点的**完整技术方案**（架构链路、数据模型、接口协议、核心类设计、默认参数、风险应对）见 [`docs/tech-solutions.md`](docs/tech-solutions.md)。

## 迭代路线

- **P0（首版 MVP）**：登录 → 建应用（对话型）→ 配模型 → 建知识库传文档 → 对话 + 引用溯源 → 成本/用量日志 → API Key 嵌入。工作流首版 6-8 个节点：开始/结束、LLM、知识检索、条件分支、变量聚合、HTTP 请求、MCP 工具、代码执行。
- **P1**：文档级权限、企业 IM 机器人 + SSO、审计日志、轻量标注/评测。
- **P2**：敏感词/脱敏、用量预算审批、内部模板市场、HTTP/代码执行等高级节点补全。

## 构建 / 测试命令

### 环境要求（本机）

- **JDK 21**：本机路径 `D:\Java\jdk21`（Temurin 21.0.7）。注意：本机默认 `JAVA_HOME` 指向 JDK 8（`D:\Java\jdk1.8.0_181`），**构建前必须切到 JDK 21**，否则 `--release 21` 编译失败。
- **Maven**：3.6.3+，本机 `D:\apache-maven-3.6.3`。
- 本地仓库 `D:\repository`、镜像 alimaven：配置于 `D:\apache-maven-3.6.3\conf\settings.xml`（无需手动干预）。

### 常用命令（在 `backend/` 下执行，或加 `-f backend/pom.xml`）

```bash
# 切到 JDK 21（Git Bash）
export JAVA_HOME="D:/Java/jdk21" && export PATH="$JAVA_HOME/bin:$PATH"

# 全量构建（编译 + 测试 + 打可执行 jar）
mvn clean install

# 跳过测试构建
mvn clean install -DskipTests

# 只做模型校验（不下载依赖、不编译）
mvn validate

# 运行（hify-app 打出的可执行 jar）
java -jar hify-app/target/hify-app-0.1.0-SNAPSHOT.jar
```

- 可执行 jar 由 `hify-app` 的 `spring-boot-maven-plugin` `repackage` 生成（该 goal 已由 `spring-boot-starter-parent` 绑定到 package 阶段，子模块勿重复声明）；启动类约定 `com.hify.HifyApplication`（`@SpringBootApplication(scanBasePackages="com.hify")`）。
- 前端 `hify-web/` 为独立 npm 工程（Vite）：`npm run dev` 开发（默认 5173，`/api` 代理到 8080）、`npm run type-check` 类型检查、`npm run build` 生产构建。
- UI 组件：通用控件在 `src/components/ui/`（shadcn-vue 生成，勿手改业务逻辑），表单弹窗/数字输入/多选等业务封装在 `src/components/hify-form/`。

### 已验证

- JDK 21 下 `mvn -DskipTests install` 全量构建通过，10 个子模块全部 SUCCESS，依赖（Spring Boot 3.5.4 / MyBatis-Plus / sa-token / POI / PDFBox / flexmark）解析正常。
