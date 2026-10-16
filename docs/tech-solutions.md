# 三个技术难点完整技术方案

> 对应 `CLAUDE.md`「三个技术难点」。每个方案给出：架构链路、数据模型、接口/协议、核心设计、关键参数与默认值、风险与应对。
> 约束前提：单机单应用、Servlet（非 WebFlux）、PostgreSQL + pgvector、Redis、MyBatis-Plus、OpenAI 兼容协议、无 MQ。

---

## 难点 1：LLM 流式输出（SSE）

### 1.1 目标与链路

把外部 LLM 的 token 流**实时透传**到前端，且**不占 Tomcat 线程池**。

```
前端 (fetch + ReadableStream 解析 SSE)
   │  POST /api/v1/chat/stream   (携带鉴权 + 消息体)
   ▼
ChatController ──返回 SseEmitter──► Tomcat 线程立即释放
   │
   ▼
ChatService（编排：检索 → 拼 prompt → 流式）
   │
   ▼
LlmClient（OpenAI 兼容适配器，JDK HttpClient 异步流式读取）
   │  POST {baseUrl}/chat/completions  (Accept: text/event-stream)
   ▼
外部 LLM API ──SSE: data: {"choices":[{"delta":{"content":"..."}}]} ... data: [DONE]
```

### 1.2 为什么用 SseEmitter + JDK HttpClient（零新增依赖）

- `SseEmitter` 基于 Servlet 3.1 异步上下文：Controller 返回后 Tomcat worker 线程立即释放，`send()` 不阻塞业务线程。符合「不用 WebFlux」。
- JDK 21 内置 `java.net.http.HttpClient` 支持异步 + 流式 `BodyHandlers.ofInputStream()`，**不引 OkHttp/WebFlux-client 等额外依赖**。
- 与统一返回 `Result<T>` 的关系：流式接口是例外，**直接返回 `SseEmitter`，不走 `Result` 包装**（SSE 无法被 JSON Result 包裹）。

### 1.3 核心接口设计

`com.hify.llm`（hify-module-llm）定义适配器与回调：

```java
/** OpenAI 兼容流式调用入口 */
public interface LlmClient {
    void streamChat(LlmStreamRequest req, StreamCallback callback);
}

/** 流式回调：由适配器逐 token 回调，调用方决定如何转发 */
public interface StreamCallback {
    void onToken(String deltaToken);          // 增量 token
    void onComplete(LlmUsage usage);          // 结束（携带 token 用量）
    void onError(Throwable t);
}
```

适配器实现 `OpenAiCompatibleClient`（一个实现覆盖 DeepSeek/通义/Moonshot/内部网关，差异仅 baseUrl/model/key）：

```java
public void streamChat(LlmStreamRequest req, StreamCallback cb) {
    HttpRequest httpReq = HttpRequest.newBuilder()
        .uri(URI.create(req.getBaseUrl() + "/chat/completions"))
        .header("Authorization", "Bearer " + req.getApiKey())
        .header("Content-Type", "application/json")
        .header("Accept", "text/event-stream")
        .POST(HttpRequest.BodyPublishers.ofString(buildBody(req)))
        .build();

    httpClient.sendAsync(httpReq, BodyHandlers.ofInputStream())
        .thenAccept(resp -> {
            if (resp.statusCode() != 200) { cb.onError(new LlmException("HTTP " + resp.statusCode())); return; }
            try (BufferedReader r = new BufferedReader(new InputStreamReader(resp.body(), StandardCharsets.UTF_8))) {
                LlmUsage usage = new LlmUsage();
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if ("[DONE]".equals(data)) break;
                    Delta d = objectMapper.readValue(data, Delta.class);   // choices[0].delta.content
                    if (d.content() != null) cb.onToken(d.content());
                    usage.mergeFrom(d);                                    // 累加 prompt/completion tokens
                }
                cb.onComplete(usage);
            } catch (Exception e) { cb.onError(e); }
        });
}
```

### 1.4 SSE 事件协议（前后端唯一约定）

`com.hify.framework.sse` 提供 `SseEvent` 封装。事件类型：

| event | data | 时机 |
|---|---|---|
| `meta` | `{"conversationId":"...","model":"...","ragEnabled":bool}`；工作流型应用为 `{"conversationId":"...","appType":"WORKFLOW","workflow":{"definitionId":..,"name":"..","version":..}}` | 流开始前 |
| `reference` | `{"sources":[{"docId":1,"title":"...","chunk":"...","score":0.87}]}` | 检索完成后（RAG 应用） |
| `node_started` | `{"instanceId":"...","nodeId":"llm_1","nodeType":"llm","status":"RUNNING"}` | 工作流型应用：节点开始 |
| `node_finished` | `{"instanceId":"...","nodeId":"llm_1","nodeType":"llm","status":"SUCCESS","errorMsg":null,"endTime":"..."}` | 工作流型应用：节点结束（含 SKIPPED / CANCELLED） |
| `token` | `{"content":"增量文本"}` | 每个增量 token；工作流型应用为**运行成功后一次性给出最终答案** |
| `usage` | `{"promptTokens":100,"completionTokens":50}` | 结束时 |
| `done` | `{}` | 正常结束 |
| `error` | `{"code":6000,"message":"..."}` | 出错 |

前端 `hify-web/src/utils/sse.ts` 用 `fetch` + `ReadableStream` 逐行解析（对话用 POST，不能用只支持 GET 的 `EventSource`）。

### 1.5 后端编排（hify-module-chat）

```java
@PostMapping("/stream")
public SseEmitter stream(@Valid @RequestBody ChatStreamRequest req) {
    SseEmitter emitter = new SseEmitter(0L);           // 0 = 不超时
    chatService.streamChat(req, emitter);
    return emitter;
}
```

```java
public void streamChat(ChatStreamRequest req, SseEmitter emitter) {
    // 1) RAG 检索（快路径，同步）：知识库检索 Top-K
    List<RetrievedChunk> chunks = knowledgeService.retrieve(req.getQuery(), req.getAppId(), topK);
    // 2) 拼 prompt（含引用编号 [1][2]...，见难点 3）
    List<Message> messages = buildMessages(req, chunks);
    // 3) 先发 meta + reference
    emitter.send(SseEvent.of("meta", meta));
    emitter.send(SseEvent.of("reference", refs));
    // 4) 流式在独立线程执行，不占 Tomcat 线程
    llmExecutor.execute(() -> {
        try {
            llmClient.streamChat(toLlmRequest(req, messages), new StreamCallback() {
                public void onToken(String t)  { safeSend(emitter, SseEvent.of("token", t)); }
                public void onComplete(LlmUsage u) {
                    safeSend(emitter, SseEvent.of("usage", u));
                    safeSend(emitter, SseEvent.of("done", null));
                    saveAssistantMessage(req, u);          // 落库完整回答 + 引用快照
                    emitter.complete();
                }
                public void onError(Throwable t) {
                    safeSend(emitter, SseEvent.of("error", ...));
                    emitter.completeWithError(t);
                }
            });
        } catch (Exception e) { emitter.completeWithError(e); }
    });
}

private void safeSend(SseEmitter e, SseEvent evt) {
    try { e.send(evt.toSseEvent()); }
    catch (IOException ignored) { /* 客户端断连，由 onError 清理 */ }
}
```

**prompt 历史裁剪（2026-10-13 落地，替代原「固定 10 轮」）**：改为 token 预算驱动。
`hify.chat.prompt-token-budget`（默认 4000）是**整段 prompt**（system + 历史 + 当前输入）的预算：
从最新一条往回按 `TokenEstimator` 粗估（CJK 1 字 ≈ 1 token，ASCII 4 字符 ≈ 1 token）累加，超预算即停；
累加是**连续窗口**语义（遇到放不下的就停，不跳过它去取更旧的小消息），否则历史断裂反而更难理解。
随后**成对对齐**：丢弃开头孤立的 assistant（其提问已被截掉）与结尾孤立的 user
（上一轮失败/断连未落 assistant，留着会诱导模型去回答旧问题）。取库上限 `HISTORY_FETCH_LIMIT = 40` 条。

### 1.6 线程模型与资源清理

- `llmExecutor`：framework 里定义专用线程池（如 20 线程），仅跑「外部 LLM 读取 + send」。
- **断连处理**：客户端关闭 → `send()` 抛 `IOException` → 停止 send 并**取消上游读取**（关闭 `InputStream` / `HttpClient` 请求），避免线程泄漏。
- **超时**：SseEmitter 设 0（无超时）；外部 LLM 请求设 `HttpClient` 读超时（如 300s）。流结束/异常必须 `complete()` 或 `completeWithError()`，否则连接悬挂。
- **成本采集**：`onComplete` 拿到 `LlmUsage`，在写 `llm_call_log` 时把**价格快照**（单价×token 数）一并写入（见 CLAUDE.md「消除环」约定）。

### 1.7 风险与应对

| 风险 | 应对 |
|---|---|
| 前端断连后后端继续消耗 token | 捕获 IOException，取消上游流 |
| SseEmitter 未 complete 导致连接悬挂 | onToken 结束/异常路径必 complete；finally 兜底 |
| 外部 LLM 非 SSE 返回 | 检测 `Content-Type`，非 `text/event-stream` 走一次性 `onError` |
| 中间层网关缓冲 SSE | 部署侧关闭反向代理缓冲（`X-Accel-Buffering: no`），方案里注明 |

---

## 难点 2：工作流编排引擎

### 2.1 目标

前端 LogicFlow 画 DAG → 后端 DAG 执行引擎：**节点调度、变量作用域、条件分支、节点间数据传递**，执行过程可视化回显。

**MVP 只跑无环图**（环直接报错，理由见 2.7），循环由 P1 的迭代容器节点承担。

### 2.2 节点类型（MVP 8 个）

开始、结束、LLM、知识检索、条件分支、变量聚合、HTTP 请求、代码执行。
（P2 再补：循环节点、批处理、子流程。）

### 2.3 数据模型（wf_ 表）

| 表 | 关键字段 | 说明 |
|---|---|---|
| `wf_definition` | id, app_id, name, graph_json(jsonb), version, status | 工作流定义，graph_json 存 LogicFlow 图（nodes+edges） |
| `wf_instance` | id, definition_id, status(RUNNING/SUCCESS/FAILED), input_json, output_json, error_msg, start_time, end_time | 一次运行实例 |
| `wf_node_exec` | id, instance_id, node_id, node_type, status, input_json, output_json, error_msg, start_time, end_time | 每个节点的执行记录 |

`graph_json` 就是 **LogicFlow 原生图形**（不做转换层，前端 `getGraphData()` 直接存、直接读）：

```json
{
  "nodes": [
    {"id": "start_1", "type": "start", "x": 200, "y": 200,
     "text": {"x": 200, "y": 200, "value": "开始"}, "properties": {"config": {}}},
    {"id": "kb_1", "type": "knowledge_retrieval", "x": 400, "y": 200,
     "properties": {"config": {"kbIds": ["3"], "query": "{{inputs.question}}", "topK": 5}}},
    {"id": "llm_1", "type": "llm", "x": 600, "y": 200,
     "properties": {"config": {"modelId": "2", "prompt": "根据资料回答：{{outputs['kb_1'].text}}"}}},
    {"id": "branch_1", "type": "branch", "x": 800, "y": 200,
     "properties": {"config": {"cases": [
        {"label": "命中知识库", "expression": "#{outputs['kb_1'].sources.size() > 0}"},
        {"label": "兜底", "expression": "default"}]}}}
  ],
  "edges": [
    {"id": "e1", "sourceNodeId": "start_1", "targetNodeId": "kb_1"},
    {"id": "e2", "sourceNodeId": "kb_1", "targetNodeId": "llm_1"},
    {"id": "e3", "sourceNodeId": "llm_1", "targetNodeId": "branch_1"},
    {"id": "e4", "sourceNodeId": "branch_1", "sourceAnchorId": "branch_1-out-0", "targetNodeId": "end_1"},
    {"id": "e5", "sourceNodeId": "branch_1", "sourceAnchorId": "branch_1-out-1", "targetNodeId": "end_1"}
  ]
}
```

四条与「直觉写法」不同的约定，**以这个为准**：

1. **节点配置在 `properties.config`**，不是节点顶层 `config`——LogicFlow 把自定义数据统一收在 `properties` 里。
2. **边用 LogicFlow 原生字段 `sourceNodeId` / `targetNodeId` / `sourceAnchorId`**，不是 `source` / `target` / `sourceHandle`。
3. **分支靠位置化锚点**：`sourceAnchorId` 形如 `{节点id}-out-{序号}`，序号即 `cases` 数组下标（从 0 起，与画布右侧锚点「从上到下」的顺序一致）。**不看连线上的文字**——改分支名不会让已连好的线走错。
4. **节点 id 可读**（`start_1` / `llm_2`），由前端 `createNodeId` 生成，用于变量引用 `outputs['llm_1']`。

> `text` 的形态：写入时可以是字符串，但 `getGraphData()` 回读出来是 `{x, y, value}` 对象，引擎两种都要能接。

### 2.4 变量作用域与引用语法

- **全局作用域**：运行入参 `inputs`（**复数**；start 节点的输出就是它本身）。
- **节点输出**：每个节点执行完，其 output 写入 `outputs[nodeId]`，全局可读。
- **变量引用语法**（用 Spring 内置 **SpEL** 求值，零额外依赖）：
  - 字符串内插：`{{ expr }}`，如 `{{outputs['kb_1'].text}}`、`{{inputs.question}}`
  - 条件判断：`#{ expr }`，返回 boolean，如 `#{outputs['kb_1'].sources.size() > 0}`
- 节点执行前，引擎用 `VariableResolver` 把节点 config 里所有 `{{...}}` 解析成实际值，再交给节点执行。
- **整个字符串恰好是一个 `{{ }}` 时保留原始类型**（数字还是数字、数组还是数组），这样才能写出 `"topK": "{{inputs.k}}"`；只有拼接场景（前后还有别的字符）才转成字符串。
- Map 上取不存在的 key **直接抛错**（`inputs.qustion` 拼错即失败），这是刻意的快速失败。确实可能缺失的上游（被分支跳过的节点）用安全导航 + Elvis 兜底：`{{outputs['llm_1']?.text ?: '（无）'}}`。

**分支条件的两种写法**（`cases[].expression`）：

| 写法 | 例子 | 适用 |
|---|---|---|
| 文本等值 | `{{outputs['llm_1'].text}} = code` | 「模型输出是不是某个词」——最高频的分支，不必写 SpEL |
| SpEL 条件 | `#{inputs.score > 60}` | 复杂条件（数值比较、方法调用、多条件组合） |

文本等值也支持 `==` 与 `!=`，两侧都能取值（`{{outputs['llm_1'].text}} = {{inputs.expected}}`）。

**识别规则刻意收紧**：只有当比较符**左侧含 `{{ }}`** 时才按文本等值处理，否则一律当 SpEL。这样 `inputs.score == 60` 不会被误判成「文本 `inputs.score` 等于文本 `60`」而静默返回 false——**任何写法要么给出正确结果、要么抛错，没有悄悄判错的路径**。

**为什么 branch 节点的 `cases` 不做预内插**：文本等值必须在 `{{ }}` 被替换**之前**切出「左值 / 右值」的边界。否则模型若输出含 `=` 的内容（如 `a=b`），内插后的 `a=b = code` 切分就错位了。引擎为此提供 `WorkflowNodeHandler.rawConfigKeys()`，让节点声明「这些配置我自己解析」。

### 2.5 执行引擎核心类

引擎内部类**全部平铺在 `service/`**（不新增子包，守 `code-organization.md` 的「固定 6 层」）：

```java
record NodeDef(String id, String type, Map<String,Object> config, Object text) {}
record EdgeDef(String id, String source, String target, String sourceAnchorId) {}
record NodeCompletion(String nodeId, NodeRuntimeStatus status, String errorMsg) {}

record NodeExecutionContext(
    Long instanceId, Long appId, String nodeId, String nodeType,
    Map<String,Object> config,                          // 已解析
    Map<String,Object> inputs,                          // 运行入参
    Map<String,Object> outputs,                         // nodeId -> 节点输出（全量快照）
    Map<String,Object> upstreamOutputs,                 // 直接上游输出合并（按 key 覆盖）
    Map<String,Map<String,Object>> upstreamByNode) {}   // 逐路上游；扇入聚合必须用这个

class WorkflowGraph {              // 运行时图模型
    // nodes() / node(id) / edges() / outEdges(id) / inEdges(id) / indegree(id)
    // startNodeId() / endNodeIds()
}

interface WorkflowNodeHandler {    // 每种节点类型一个实现
    String type();
    Map<String,Object> execute(NodeExecutionContext ctx);
    default Set<String> rawConfigKeys() { return Set.of(); }  // 声明「不要预内插」的配置键
}

class WorkflowExecutor {           // @Component 无状态入口
    void execute(Long instanceId, Long appId, WorkflowGraph graph, Map<String,Object> inputs);
}

class ExecutionRun {}              // 一次运行的运行时状态 + 调度循环（核心，见 2.6）
class WorkflowGraphParser {}       // graph_json -> WorkflowGraph，结构校验 + Kahn 环检测
class WorkflowSseRegistry {}       // instanceId -> InstanceChannel，订阅/广播/终态/ping
class VariableResolver {}          // {{ }} 内插 + #{ } 条件
class SpelEvaluator {}             // ExpressionParser + 表达式缓存 + 受限 EvaluationContext
class WorkflowNodeRegistry {}      // 按 type() 装配 8 个 handler，启动时校验齐全
class SsrfGuard {}                 // HTTP 节点地址校验
```

节点实现注册：`Map<String, WorkflowNodeHandler>`，key 为 `type()`，Spring 容器注入所有 handler bean 自动装配。

> **`upstreamOutputs` 与 `upstreamByNode` 的区别很重要**：前者按 key 合并，两条腿都产出 `text` 时会互相覆盖，而且底层是 `ConcurrentHashMap`（顺序不定）；扇入节点要「逐路都要」时必须用后者。

### 2.6 调度算法（协调器模型 + 边裁决计数）

**一次运行 = 1 个协调器循环 + N 个节点任务**。协调器只做「poll 完成事件」和「提交节点」；节点任务从不阻塞等待别的节点。

```
run():
  初始化 status=PENDING / undecidedIn[节点]=静态入度 / anyActivated[节点]=false
  outputs[start] = inputs; submitNode(start)
  while true:
    c = completions.poll(200ms)
    if c == null: if inFlight == 0: break; else continue   // 没有在途任务才算跑完
    handleCompletion(c)                                     // 可能提交下游、可能标记 SKIPPED
    if aborted && inFlight == 0: break
  finalizeInstance()

submitNode(id):        // 只在协调器线程调用
  inFlight++; status[id]=RUNNING
  asyncExecutor.execute(() -> runNode(nodes[id]))

runNode(n):            // 节点线程
  execId = startExec(...); broadcast(node_started)
  try:  resolved = resolveConfig(n.config); output = handler.execute(ctx)
        outputs.put(n.id, output)                          // 先写 outputs，再 offer
  catch: FAILED
  finally: finishExec(...); broadcast(node_finished); completions.offer(...)  // 只入队，不提交
```

**边裁决计数（decided-edge counting）**——这里刻意**不用静态入度**：

- `undecidedIn[node]` 初始 = 静态入度；**每条入边在其源节点终结时恰好被裁决一次**（ACTIVATE 或 SKIP）。
- 普通节点 SUCCESS → 出边全 ACTIVATE；FAILED → 出边全 SKIP 且 `aborted=true`。
- branch 节点 SUCCESS → **只有 `sourceAnchorId == "{nodeId}-out-{选中下标}"` 的出边 ACTIVATE，其余一律 SKIP**。这一步是防死锁的关键：**没走的分支也必须发 decided 信号**，否则汇合节点的计数永远减不到 0。
- 节点被标 SKIPPED / CANCELLED → 其出边全 SKIP，继续向下游传播（**用显式工作栈迭代，不递归**，避免长图栈深）。
- `decideEdge`：计数减到 0 时，`anyActivated` 为真则 `submitNode`，否则 `markSkipped`。
- **中止 / 取消后不再新提交节点**：`decideEdge` 里若 `aborted || cancelRequested`，即使目标节点已被激活也不 `submitNode`，改为标 SKIPPED（取消场景标 CANCELLED）。
  - 没有这道闸，在途的兄弟节点一成功就会顺着出边把下游重新拉起来——一次注定失败的运行会继续发起 LLM 调用、继续烧 token，「停止运行」也会形同虚设（点完停止，在途节点一成功又拉起一批）。
  - 这里依赖一条**不变量**：能走到这个分支的 target 一定「还没提交过」。节点只在它**最后一条入边被裁决**的那一刻才可能 `submitNode`，而每条边只裁决一次（`decidedEdges` 按 `edge.id()` 去重），此后不会再有针对该节点的裁决——所以不会把在途（RUNNING）节点误标成 SKIPPED。`propagateNotRun` 撞上 RUNNING 节点会打 ERROR 日志并放弃标记，作为不变量被破坏时的兜底。

> **为什么静态入度会死锁**：两条腿汇到同一个 end 时只有一条腿被激活，另一条腿的边永远不「减 1」，end 的入度永远到不了 0，整张图卡住。**边裁决计数让每条边无论走不走都发出信号**，从根上消除这个死角。

- **为什么不会死锁**：协调器只 `poll` 和 `execute`；节点任务从不等待别的节点（只 `outputs.put` + `completions.offer`）。CallerRunsPolicy 在池满时是**内联执行**而非阻塞排队，不存在「持线程等另一个任务释放线程」的环。**绝不 `future.get()`**。
- **为什么不会栈溢出**：节点完成只 `offer` 入队，提交动作全在协调器的 `while` 循环里，是迭代不是嵌套。
- **节点失败**：任一节点 FAILED 即 `aborted`；在途节点允许跑完（阻塞中的远程调用没法安全中断，硬中断会把 `wf_node_exec` 留在 RUNNING）；**中止后不再提交新节点**，已激活但没轮到的下游节点标 SKIPPED。
- **实例终态**：`cancelRequested` → CANCELLED（优先级高于失败，见 2.9）；否则 `aborted` → FAILED（`error_msg` 带失败节点与消息）；否则有 end 输出 → SUCCESS（`output_json` = end 节点输出）；否则 FAILED（「工作流未到达结束节点」）。
- **条件分支**：依次求值 `cases[].expression`，命中第一个成立的；`"default"` 分支兜底（登记下标，只在前面的都不成立时才用）；无可命中且无 default 则报错。
- **节点重试**：见 2.9。
- **MVP 不做**：异常分支、默认值兜底、人工暂停。

### 2.7 循环（MVP 禁止）

MVP **不允许图里有环**：`WorkflowGraphParser` 用 **Kahn 拓扑排序**检测，消解数 < 节点数即报 `GRAPH_HAS_CYCLE(5008)`，消息带环路径。

> 这里**推翻了早期方案**（「条件分支 + 回边 + `edgeVisits ≤ 10`」）。回边方案要求调度器同时具备「环检测 + 每边访问计数 + 迭代上限」，而它的实际用途只有一个：让用户手搓一个 for 循环。代价是调度器复杂度翻倍，且死循环风险只能靠计数兜底——不值。
>
> **循环改由 P1 的迭代容器节点承担**（显式 loop 节点，带 loop 计数与 break 条件），图本身保持无环，调度器就能一直保持现在的简单形态。

环检测与结构校验都在**建实例之前**执行：图有问题直接报错，不建实例、不启线程，不留一条永远 RUNNING 的脏实例。

### 2.8 节点实现要点

| 节点 | 输出 | 实现要点 |
|---|---|---|
| start | 运行入参本身 | 直接把 `inputs` 作为 output |
| end | 合并所有上游输出（仅一个上游时直接取该上游 output） | 触发实例结束 |
| llm | `{text, finishReason, usage}` | 调 `hify-module-llm` 的 `LlmClient`，prompt 已由引擎解析好变量。**成功与失败两条路径都写 `llm_call_log`**（带价格快照，`appId` 用 `definition.appId`）；记日志失败不能反过来把一次成功的调用判成失败 |
| knowledge_retrieval | `{text, sources}` | 调 `hify-module-knowledge` 的 `retrieve()`（见难点 3）；text 渲染成 `[n] 文档名 / 标题路径：正文` 用 `\n\n` 拼接，sources 与 `chat_message_reference` 字段对齐；**无命中时 text 是 `""` 而不是 null** |
| branch | `{caseIndex, caseName}` | 见 2.4 的两种写法。**`caseIndex` 是引擎唯一的路由依据**，不产出别的 output |
| aggregate | `{text}` | 引擎已把 `template` 内插好，节点只做取值——**刻意不二次解析**，否则 `{{ }}` 会被解析两遍 |
| http | `{status, body}` | Spring `RestClient`（不是裸 JDK HttpClient）；**4xx/5xx 是正常输出而不是节点失败**；**SSRF 防护见 2.10** |
| code | `{text}` | 见 2.10：只做表达式加工，不执行任意代码 |

### 2.9 执行方式与进度回显

- 运行触发：`POST /api/v1/workflow/definitions/{definitionId}/run` → 校验画布 → 创建 `wf_instance(RUNNING)` → **异步执行** → 立即返回 `instanceId`。**草稿（DRAFT）也能运行**，不要求先发布。
- **并发上限**：`POST /run` 时统计 `status=RUNNING` 的实例数，超过 `hify.workflow.max-concurrent-instances`（默认 20）报 `RUN_CONCURRENCY_LIMIT(5011)`。这同时消除「CallerRunsPolicy 把整个工作流内联到 Tomcat 线程、`POST /run` 迟迟不返回」的风险。
- 进度回显：前端 `GET /api/v1/workflow/instances/{id}/events`（SSE）订阅。事件协议：

| event | data | 时机 |
|---|---|---|
| `snapshot` | 实例 + 各节点当前状态 | 订阅成功时（**必发一次**） |
| `node_started` | `{instanceId, nodeId, nodeType, status, ...}` | 节点开始 |
| `node_finished` | 同上（含 `output` / `errorMsg`） | 节点结束（含 SKIPPED / CANCELLED） |
| `instance_finished` | `{instanceId, status, output, errorMsg, endTime}` | 整次运行结束 |
| `ping` | `{timestamp}` | 每 15s，防代理掐空闲连接 |

- 画布按事件染色：RUNNING(橙) / SUCCESS(绿) / FAILED(红) / SKIPPED·CANCELLED(灰)。状态写进 LogicFlow 节点的 `properties.runStatus`，`getNodeStyle()` 据此改配色——**属性变更会触发节点重绘**。
- **订阅竞态**：节点是「**先写库、再广播**」，所以订阅晚于某节点完成时只会「错过事件」，不会「看到错误状态」；错过的那部分由 `snapshot` 补齐。因此订阅顺序是**先在锁内注册、再推快照**，最坏情况是重复事件（前端幂等），而不是丢事件。
- **「跑完才点进来」**：订阅时若实例已终态，直接推 `snapshot` + `instance_finished` 后关闭；终态通道保留 10 分钟供回放，由定时任务清理。
- **SSE 断开 ≠ 取消运行**：`send` 失败只移除该订阅者，引擎继续跑（与对话流相反，对话断连会取消上游读取）。
- 前端**不能用原生 `EventSource`**（接口是 GET 而 sa-token 走请求头），统一走 `fetch` 流式读取。
- **崩溃恢复**：单机单应用，进程一停所有在跑的实例就没了下文。启动时 `WorkflowRecoveryRunner` 把仍是 RUNNING 的实例判死（置 FAILED「应用重启，运行中断」，其下 RUNNING 的节点置 CANCELLED）。**不做自动续跑**——续跑要求每个节点幂等，而 LLM/HTTP 节点天然不幂等。

**为什么用 `asyncExecutor.execute()` 而不是 `@Async` 注解**：节点任务天然不能有外层事务——远程调用（LLM / embedding 检索 / HTTP）绝不能在事务内，否则 Hikari 那 10 个连接会被长事务占死。用 `execute()` 提交，节点任务就没有外层事务边界。

#### 主动取消运行

`POST /api/v1/workflow/instances/{instanceId}/cancel`。运行中的 `ExecutionRun` 存在 `WorkflowRunRegistry`（`instanceId → run`），取消就是给那个 run 置一个 `volatile boolean cancelRequested`。

- **只停止调度，不打断在途节点**：一次阻塞中的 LLM HTTP 调用没法安全中断，硬中断会把 `wf_node_exec` 留在 RUNNING。在途节点跑完、各自写真实终态，之后协调器收尾。
- **协调器 break 条件**：`(aborted || cancelRequested) && inFlight == 0`。
- **取消检查刻意放在任务体内**，而不是 `executor.execute()` 之前：`CallerRunsPolicy` 会在池满时把任务**内联**到协调器线程上执行，提交前的检查挡不住「检查完才被取消」——一次 120s 的 LLM 调用会在取消之后才开始，而且整个期间协调器被占住，连 200ms 的轮询都做不了。
- **注册必须先于提交异步任务**（同步完成）。若注册放在任务体内，则「`run()` 已返回、任务还没开跑」这个窗口里到达的取消会找不到 run，接口只能兜底把实例置 CANCELLED，而任务随后照跑不误。
- **取消优先于失败**：用户点了停止就该看到「已取消」，而不是「失败：节点 llm_1 超时」。代价是并发失败原因会被吞掉，所以置 CANCELLED 时若 `aborted` 已置位，把中止原因追加进 `error_msg`（`"用户取消运行（同时有节点失败：…）"`）保留现场。
- **幂等**：实例已是终态（点两次、或点的时候刚好跑完）直接返回成功，不报错。终态写入是 CAS（`WHERE status='RUNNING'`），先写到的那个才是权威；写失败的那条路径不再广播 SSE，免得把前端看到的状态改回去（CANCELLED 变 FAILED）。
- **兜底**：实例 RUNNING 但注册表里没有 run（单机单应用下理论上不该发生，重启遗留的孤儿在启动时已被 `WorkflowRecoveryRunner` 置 FAILED）→ 直接置终态，避免出现「永远取消不掉」的实例。
- **不新增事件类型**：走既有的 `finishInstance` → `sseRegistry.finish` 广播 `instance_finished`（status=CANCELLED）。
- 前端「运行明细」抽屉在实例 RUNNING 时自己订阅事件流，收到事件就重拉（合并 300ms 窗口内的多条事件，避免成串请求）。列表页仍用 3 秒轮询——一条连接看 N 个实例，SSE 反而要 N 条。

#### 节点重试

只重试**明确可重试**的瞬时故障，确定性错误一次就报错。

- 引擎只重试 `WorkflowNodeRetryableException` 这一个类型（`WorkflowException` 的子类）。确定性错误（SpEL 求值失败、图错误、配置缺失）压根不抛它，于是 `code` / `branch` 这类纯确定性节点天然不重试，不需要单独配白名单。
- 分类规则：`LlmException` 的 `CONNECTION_ERROR` 可重试；`HTTP_ERROR` 仅当状态码 `429` 或 `>= 500` 可重试（`LlmException` 为此加了结构化的 `httpStatus` 字段——解析 message 字符串太脆）。**`TIMEOUT` 不重试**：它只在 `InterruptedException` 时产生，真实的 HTTP 读超时会以 `CONNECTION_ERROR` 出现。
- **HTTP 节点只对幂等方法重试**（GET/HEAD/PUT/DELETE）：POST 重试可能把请求重复提交给对方（下单、扣款之类），宁可失败也不制造重复副作用。4xx/5xx 仍不算节点失败（错误码是节点的正常输出），不受影响。
- 配置：全局 `hify.workflow.retry.max-attempts`（默认 3）、`backoff-ms`（默认 500，指数退避）、`max-backoff-ms`（默认 4000）；按节点覆盖 `properties.config.retry = {maxAttempts, backoffMs}`，从**原始 config** 读（不经内插）。
- **落库仍只有一行** `wf_node_exec`：重试次数体现为最终失败时 `error_msg` 追加「（已重试 N 次）」；重试后成功打 WARN 日志。不把 attempts 塞进 input/output，避免污染节点配置与输出契约。
- **`llm_call_log` 会多行**：重试 3 次留下 N-1 条 FAILED + 1 条 SUCCESS。这是正确的计费口径（每次调用真的花了 token），不做去重。
- **退避 sleep 占线程**：`asyncExecutor` 是 core 4 / max 8 / CallerRunsPolicy，退避会占着池线程，最坏情况下节点被内联到协调器线程上跑。所以退避**必须封顶**（默认 4s）且 `max-attempts` 保持小，把最坏占用压在秒级。
- 知识库的 `EmbeddingServiceImpl` 有两条先例值得记：**400 等参数类错误重试必然再失败，直接不重试**；**429 用自适应间隔翻倍**（固定退避重试 429 可能放大限流）。工作流这里先用朴素指数退避。

### 2.10 代码执行 / HTTP 节点安全（必须遵守）

- **代码执行节点**：MVP **禁用任意代码执行**，降级为「变量映射 / 模板 / 表达式」（SpEL），只做数据加工。任意代码（JS/Python）放 **P2**，且必须：GraalJS 沙箱或独立进程、**超时 + 内存限制 + 禁网络 + 禁文件系统**，管理员白名单开启，默认关闭。
  - 沙箱用 `SimpleEvaluationContext`（**绝不用 `StandardEvaluationContext`**）：天然禁 `T(...)`、`new`、bean 引用。再加文本黑名单（`T(` / `new ` / `.class` / `getClass` / `getClassLoader` / `forName` / `Runtime` / `ProcessBuilder` / `System`）+ 表达式长度上限；表达式按字符串缓存。
  - 节点声明 `rawConfigKeys() = {"expression"}`：`{{X}}` 若被引擎预内插就会被拍成字面量文本，所以表达式由节点自己改写（`{{X}}` → `(X)`）后交给 SpEL。
- **HTTP 节点**（`SsrfGuard`）：防 SSRF——scheme 必须 http/https；拒绝 userInfo；`InetAddress.getAllByName` 解析出**全部**地址逐个校验（loopback / link-local / site-local / any / multicast / CGNAT `100.64/10` / 保留段 / IPv6 `fc00::/7`；IPv4-mapped IPv6 先 unwrap）。
  - **必须按解析后的 IP 判定**，这样 `http://2130706433/` 这类十进制写法会被归一化成 `127.0.0.1` 后拦下。
  - **`HttpClient.Redirect.NEVER`**（关键：默认会跟随 302 跳到内网）。
  - 可选域名白名单 `hify.workflow.http.allowed-hosts`（留空 = 不启用，仍拦内网）；响应体上限 1MB；connect 10s / read 30s；复用单个客户端实例。
  - **残余风险**：DNS 重绑定（校验用的 IP 与连接时解析的 IP 可能不同）——MVP 用 `Redirect.NEVER` + 白名单缓解，彻底解决需自建 socket 钉 IP，列 P2。

---

## 难点 3：RAG 质量

### 3.1 目标与链路

```
上传 → 解析(POI/PDFBox/flexmark) → 清洗 → 分段(段落+重叠) → embedding(外部API) → 存 pgvector
检索: query → embedding → pgvector cosine 相似度 → Top-K + 阈值过滤 → 引用编号 → 拼 prompt
```

### 3.2 文档解析（统一中间格式）

| 类型 | 解析器 | 说明 |
|---|---|---|
| docx | Apache POI (XWPF) | 遍历段落 + 表格，保留标题样式层级 |
| pdf | PDFBox | 提取文本；**扫描件（无文本层）不支持，提示用户** |
| md | flexmark | 转 AST，按标题/段落/列表提取 |

统一产出 `List<ParsedBlock>`：

```java
record ParsedBlock(String text, int headingLevel, String titlePath, int pageOrOffset) {}
// titlePath：如 "第二章/2.1 概述"，用于引用定位与标题聚合
```

解析是**异步任务**（`@Async` + `kb_document.status` 状态表 PENDING/PROCESSING/SUCCESS/FAILED），大文件不阻塞上传接口。

### 3.3 清洗

去页眉页脚、多余空白与换行、乱码字符；表格转文本描述；归一化标点。清洗规则做成可插拔的 `TextCleaner`。

### 3.4 分段策略（自写：段落 + 重叠窗口）

**原则：按语义边界切，不按固定字符硬切。**

算法（`ChunkingStrategy`）：

1. 按 `ParsedBlock` 聚合：优先**标题聚合**（一个标题 + 其下属内容 = 一个语义块，headingLevel 决定粒度）；无标题时按段落聚合。
2. 控制块大小：目标 `chunk_size`（默认 500 tokens，约 700 汉字）。超长块（超长段落/表格）按**句子边界**二次切分。
3. **重叠窗口**：相邻 chunk 保留 `chunk_overlap`（默认 100 tokens / 1~2 句），保证跨块语义连续。
4. 记录 `titlePath`、`chunk_index`、原文 `char_offset`，供引用溯源定位。

参数（知识库级可配）：`chunk_size`（200~1000，默认 500）、`chunk_overlap`（0~300，默认 100）、`标题聚合开关`（默认开）。

### 3.5 Embedding

- 调 OpenAI 兼容 `/embeddings` 接口（复用 `hify-module-llm` 的适配器），**批量**：每批 10 段（`hify.knowledge.embedding-batch-size`），失败重试 3 次。
  批量上限因供应商而异（火山方舟 Agent Plan 的 embeddings 单请求 `input` 上限 10，超限返回 400 `InvalidParameter`）；
  收到 400 时 `EmbeddingServiceImpl` 自动二分拆批重下，单条仍被拒才报 4012，故批量值不必逐家调参。
- 维度由模型定（OpenAI text-embedding-3: 1536/3072；bge-m3: 1024；doubao-embedding-vision: 2048），建表按实际维度。
  **当前实际为 2048**（火山方舟 `doubao-embedding-vision`，该网关不支持 `dimensions` 参数），由 `V7__kb_segment_embedding_2048.sql` 把 `kb_segment.embedding` 从 1536 改到 2048 并重建 HNSW 索引；应用侧维度由 `hify.knowledge.embedding-dimension` 校验，不符报 4015。
- 异步批量写入 + 状态表，进度可查。

### 3.6 存储与索引（pgvector）

```sql
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE kb_segment (
    id            bigint PRIMARY KEY,
    kb_id         bigint NOT NULL,
    document_id   bigint NOT NULL,
    chunk_index   int    NOT NULL,
    content       text   NOT NULL,
    title_path    text,
    token_count   int,
    char_offset   int,
    embedding     vector(2048),     -- 维度随 embedding 模型（当前 doubao-embedding-vision = 2048，见 3.5）
    deleted       int    DEFAULT 0,  -- @TableLogic
    create_time   timestamp,
    update_time   timestamp
);

CREATE INDEX idx_kb_segment_embedding ON kb_segment
    USING hnsw ((embedding::halfvec(2048)) halfvec_cosine_ops)   -- vector 类型 HNSW 上限 2000 维，故用 halfvec 表达式索引
    WHERE deleted = 0;
```

- 索引选型：内部 10-20 人、文档量不大，**HNSW**（查询快）足够；若日后量大且内存敏感再换 IVFFlat（需 `lists` 参数）。
  **注意维度上限**：`vector` 类型的 hnsw/ivfflat 最多 2000 维，当前 2048 维只能建 `(embedding::halfvec(N))` 表达式索引；
  索引缺失时检索退化为精确顺序扫描，结果仍正确（见 `V7__kb_segment_embedding_2048.sql`）。
- 检索 SQL（CLAUDE.md 已定）：
  `SELECT ... FROM kb_segment WHERE kb_id=? AND deleted=0 ORDER BY embedding::halfvec(2048) <=> :vec::halfvec(2048) LIMIT :topK`
  （`<=>` 为 cosine distance，相似度 = `1 - distance`；ORDER BY 表达式须与索引表达式一致才能命中 HNSW）

### 3.7 检索参数（可配置）

| 参数 | 默认 | 范围 | 说明 |
|---|---|---|---|
| `top_k` | 5 | 1~20 | 返回块数 |
| `threshold` | 0.5 | 0~1 | 相似度低于阈值丢弃（注意：不同 embedding 模型的相似度分布不同，需按模型调） |
| `同文档去重` | 开 | — | 同一文档最多保留 top 2 块，避免单一长文档霸榜 |

检索流程：

```
query -> embedding -> pgvector 召回 2*top_k -> 按阈值过滤 -> 同文档去重 -> 取 top_k
```

（重排、混合检索见 3.9，P1。）

### 3.8 引用溯源

- **prompt 编号**：把检索到的块拼进 prompt，每块加编号 `[1] [2] [3]`，并在 system prompt 中要求 LLM 回答时用 `[编号]` 标注出处：

```
请仅根据以下资料回答问题，并在回答中用 [n] 标注引用：
[1] 《xx.pdf》§2.1：内容……
[2] 《xx.pdf》§3.2：内容……
```

- **前端渲染**：回答中的 `[1]` 转成可点击角标，展示来源（文档名 + 标题路径 + 块内容 + 相似度分数）。
- **溯源快照表** `chat_message_reference`（message_id, segment_id, score, chunk_content_snapshot）：回答落库时把「当时的引用」快照存下，**避免文档后续更新影响历史回答的引用展示**。
- **完整性校验（P1）**：提取回答中所有 `[n]`，过滤无效编号；MVP 接受「提示式溯源」的误差。

### 3.9 质量优化路线（按优先级）

| 手段 | 阶段 | 说明 |
|---|---|---|
| 标题聚合分段 + 重叠窗口 | P0 | 见 3.4 |
| Top-K/阈值可配 + 同文档去重 | P0 | 见 3.7 |
| **混合检索**（向量 + BM25 关键字） | P1 | pgvector 无 BM25，用 PostgreSQL `tsvector` + `ts_rank` 全文检索，与向量结果 **RRF** 融合排序 |
| **重排 rerank** | P1 | 召回 2×Top-K 后，用 rerank 模型或 LLM 打分精排到 Top-K |
| Query 改写/多查询扩展 | P2 | 用户问题先做改写/拆解，提高召回 |
| 轻量评测 | P1 | 用「评测」功能自动算检索命中率（hit@k）与答案质量，量化 RAG 效果 |

### 3.10 文档级权限（P1）

检索 SQL 追加 `document_id IN (用户可访问文档集合)` 过滤（或 `kb_segment` 关联文档权限表），在 `hify-module-knowledge` 内实现；MVP 单空间暂全员可见。

---

## 成本/用量（hify-module-cost）

不是难点，但口径与正确性的坑不少，单列一节。数据源是既有的 `llm_call_log`——chat 对话与工作流 LLM 节点在**调用当下**就把价格快照写进去（`input_unit_price` / `output_unit_price` / `total_cost`），cost 模块只读不写。

### 4.1 两条方向相反的主线

`docs/db-standards.md` §3.2 有两条方向相反的硬规，各管一半：

| 硬规 | 落到哪 |
|---|---|
| **预聚合，不扫明细** | 看板（总览 / 每日趋势 / 按应用 / 按模型）**只查 `cost_usage_stat`** |
| **日志查询单表 + 限时间范围** | 明细**只查 `llm_call_log`**，时间范围必填（缺失报 7003） |

一个响应返回四部分（`GET /api/v1/cost/dashboard`）而不拆三个接口：四者共享同一组筛选与同一个时间窗口，拆开只会让前端多打三次请求。趋势里区间内无数据的日期由**后端补 0 行**，否则「近 7 天」只返回 3 行看起来像丢数据。

### 4.2 预聚合：10 分钟窗口 + 自愈起点

表按**天**聚合（唯一键 `stat_date, app_id, model_id`），只在凌晨跑批会让用户点开「今天」看到空白。所以定时任务每 10 分钟重算一个窗口，当天数据近实时。

窗口起点**不写死 `today - 2`**：

```java
LocalDate from = costUsageStatMapper.selectMaxStatDate();          // 聚合表最后一天，可空
if (from == null) from = costCallLogMapper.selectEarliestDate();   // 首次运行 → 全量回填
if (from == null) return 0;                                        // 源表也空，无事可做
from = from.minusDays(2);                                          // 重叠 2 天
```

写死 `today - 2` 时，停机 10 天再启动，中间 8 天会**永久缺失**；从「已有数据的最后一天」往前推则是自然补齐的。重叠 2 天用来覆盖 `LlmCallLogServiceImpl.record` 是 `@Async` 落库、可能跨零点到达的情况。首次运行自动退化成全量回填，**所以不需要额外的 `ApplicationRunner`**。

聚合 SQL 的 `WHERE` 用**范围**（`create_time >= ? AND create_time < ?`）而不是 `DATE(create_time) = ?`——db-standards §2.6 禁止对索引列套函数，套了 `idx_llm_call_log_create_time` 就失效。`::date` 只出现在 SELECT / GROUP BY。

### 4.3 为什么是 upsert 而不是 delete + insert

```sql
INSERT INTO cost_usage_stat (...) VALUES <foreach>...
ON CONFLICT (stat_date, app_id, model_id) DO UPDATE SET
    ..., update_time = EXCLUDED.update_time, deleted = 0
```

- upsert 天然幂等，可安全重复执行/并发；delete + insert 会写放大（每 10 分钟整窗重写）、留下「已删未插」的窗口、且两个重建并发时后者撞唯一键回滚。
- **`uk_cost_usage_stat` 没有 `deleted = 0` 谓词**，逻辑删掉的行会一直占着唯一键。`DO UPDATE` 里显式 `deleted = 0` 是兜底，也让「误删后重算能自愈」。
- 所有**原生 XML** 里查 `cost_usage_stat` 的语句必须显式写 `deleted = 0`：原生 SQL 不会被自动追加逻辑删条件，漏了会让 `idx_cost_usage_stat_date` 部分索引失效，并把逻辑删的行算进统计。
- 空结果集要**提前 return**（空 `foreach` 会生成非法 SQL）；批量按每 500 行分片（首次全量回填时组合数可能上千）。

### 4.4 `@Scheduled` 与 `@Transactional` 必须在两个 bean 里

调度（`CostStatScheduler`）与事务方法（`CostStatAggregator.aggregateRecent`）**分属两个 bean**。同体时 `@Scheduled` 方法里的 `this.aggregateRecent()` 会绕过 Spring 代理，让 `@Transactional` **静默失效**——聚合写入退化成自动提交，分片之间失去原子性（前 500 行成功、后 500 行失败会留下半截结果）。这是本模块最容易踩且最不报错的坑。

- `fixedDelay` 而非 `fixedRate`：上一轮跑完才计时，跑批变慢不会堆积。项目无 cron 先例，沿用 `WorkflowSseRegistry` 的 `fixedDelay` 写法。
- 用 `RedisLock`（`com.hify.framework.util.RedisLock`）防并发重复任务，锁 15 分钟兜底。
- **`@Scheduled` 默认单线程调度器与 SSE 心跳共用**（`WorkflowSseRegistry` 的 ping / 清理）。首次全量回填可能跑几秒，会短暂占住它——可接受，但要意识到。
- 刻意**不做手动重算接口**：cost **不能依赖 system**（依赖规则只写了 `cost → llm`），拿不到当前用户角色；项目也没有 sa-token 角色体系。挂在 `/actuator/**` 也不行——那条路径在白名单里，等于无鉴权暴露。

### 4.5 cost 对 `llm_call_log` 只有读能力

`CostCallLogMapper` **刻意不继承 `BaseMapper`**：若写成 `extends BaseMapper<LlmCallLog>`，一个本该只读的模块会凭空拿到 `insert/updateById/deleteById` on `llm_call_log`。`@MapperScan("com.hify.**.mapper")` 对无 BaseMapper 的接口照样注册，只要 XML 的 `namespace` 与方法 `id` 对得上。

同理，`docs/code-organization.md` §3.1 只允许跨模块导入目标的 `service` 接口与 `dto`，**不允许导入 `mapper` / `domain`**。所以 cost 侧**没有**注入 `com.hify.llm.mapper.LlmCallLogMapper`，而是把对 `llm_call_log` 的全部读取（聚合 + 分页）放进自己的 `CostCallLogMapper.xml`。代价是这张表的读 SQL 分散在两个模块，收益是 cost 的 Java 代码对 `com.hify.llm.*` 零 import。

### 4.6 口径与已知限制（页面文案要照此写）

- **`call_count` 含 FAILED / TIMEOUT**，而失败的调用 token 与成本是 0。所以「调用次数」≠「成功次数」；聚合表**没有 status 维度，做不出成功率**。页面别把次数写成「成功调用」。
- **成本口径不含 embedding**（知识库向量化不写 `llm_call_log`），文案别写「全部成本」。
- **明细没有 `user_id` / `conversation_id` / `node_id`**，页面不要承诺「谁调的 / 哪个对话 / 哪个节点」。
- `COALESCE(app_id, 0)` 的 `0` 是「未归属」哨兵（雪花 id 不会为 0）。前端 map 要**预置 `'0' → 未归属`**，否则会渲染成「已删除(0)」误导。
- `create_time` 是 `timestamp`（无时区），`::date` 按 JVM 默认时区切分；应用写入用的也是 `LocalDateTime.now()`，所以**内部自洽**，但部署到默认 UTC 的容器时会与用户理解的「今天」差一天。建议部署参数带 `-Duser.timezone=Asia/Shanghai`。
- 分页封顶：看板区间 ≤ 366 天（7002）、明细区间 ≤ 90 天（7002）、`page * pageSize ≤ 1000`（7004），对应 db-standards §4.2 的深分页限制。

## 审计日志（hify-module-audit）

不是难点，但有一个被模块依赖规则逼出来的关键设计，单列一节。表 `audit_operation_log` / `audit_login_log` 在 V1 就建好了（只增、无 `deleted`），本模块只补写入与查询。

### 5.1 `@Log` 注解为什么放 framework

`system / llm / knowledge / workflow` 都被审计，但业务模块间**不允许平级依赖**，而注解类必须被这些模块编译期可见。解法是把横切关注点拆两层：

| 层 | 位置 | 内容 |
|---|---|---|
| 注解 | `hify-framework`（`com.hify.framework.log.Log` / `LogType`） | 纯标记，与 `TraceIdFilter` 同包 |
| 切面 + 落库 + 查询 | `hify-module-audit`（`AuditLogAspect` 等） | 切点 `@annotation(Log)`，代理对模块边界透明 |

被审计方只依赖 framework（本来就有），**audit 对所有人零依赖、无环**。这比 Spring 事件解耦更直白：不需要事件定义、没有监听顺序问题。

### 5.2 切面的三个刻意决定

1. **同步写**：审计的意义在于不丢，内部系统多一次单行 insert 的毫秒级开销可接受；落库异常只打 error 日志，**绝不影响业务结果**（审计是旁路，不是事务的一部分）。
2. **切面在 Controller 层**：业务事务在 service 层，方法正常返回即事务已提交；异常路径同样进 finally——所以**登录失败也能留痕**（username 从入参回显）。
3. **参数/结果全量脱敏**：`ParamMasker` 按字段名黑名单（password / oldPassword / newPassword / apiKey / secret / token / authorization，小写比较）递归替换为 `***`，**登录接口返回体里的 token 同样被抹掉**。审计只需要知道「传了」，不需要知道「传了什么」。

打点范围：只打**写操作**（POST/PUT/DELETE），GET 查询不产生审计行；登录/登出/改密必打。当前 19 个端点：system 用户/ApiKey/应用/认证、llm 提供商/模型、knowledge 知识库/文档（upload 只记文件名+大小，文件内容不入审计）、workflow 定义/运行/取消。

### 5.3 操作人用户名怎么拿（不反向依赖 system）

`audit_*` 不能依赖 system 查 `sys_user.username`。解法：**登录成功时把 username 写进 sa-token Token-Session**（`AuthServiceImpl` 里一行 `StpUtil.getSession().set("username", ...)`），切面读当前 token 的会话。sa-token 是会话基础设施，system 本来就在用，不构成模块依赖。登录失败没有会话，退而从入参 JSON 里抓 `username` 字段。

### 5.4 查询接口与硬规

- `GET /api/v1/audit/operation-logs` / `login-logs`：**强制时间范围**（8003，db-standards §3.2.5），跨度 ≤ 90 天（8002），起止倒置 8001，`page * pageSize ≤ 1000`（8004）——与 cost 模块完全同构。
- 分页排序 `ORDER BY create_time DESC, id DESC`（同毫秒记录按 id 决胜，db-standards §4.4）。
- 查看权限：沿用「权限从简」，所有登录用户可见（与 cost 一致）；后续若做管理员限定，在全局拦截器上加角色判断即可，不动本模块。
- domain **不继承 BaseEntity**（只增表无 `deleted` 列，`llm_call_log` 同款）；`create_time` 由切面显式赋值。
- 按月分区 / 留存清理：db-standards §3.2.6 已立规（`audit_*` 保留 N 个月），数据量大了再做，本轮不做。

---

## 开放对话接口（`POST /v1/open/chat/completions`）

把平台嵌进调用方自己的系统（IM 机器人、内部工具）用，**OpenAI 兼容**——`openai-python` / `openai-node` 改个 `base_url` 就能用。落在 `hify-module-chat`（`OpenChatController` / `OpenChatServiceImpl`），鉴权层是 framework 现成的 `OpenApiAuthInterceptor`。

### 6.1 无会话：历史由调用方自带，应用由 Key 决定

内部对话（`/api/v1/chat/stream`）是「会话式」的：有 `chat_conversation` / `chat_message`、有引用快照、appId 是入参。开放接口**刻意全都不做**：

| 维度 | 内部对话 | 开放接口 |
|---|---|---|
| 历史 | 从库里按会话读 | 调用方在 `messages` 里自带，**不落库** |
| 应用 | 请求体 `appId` | `sys_api_key.app_id`（`OpenApiContext` 里的 principal） |
| 引用 | `chat_message_reference` 快照 | 只回本次响应，不落库 |
| 鉴权 | sa-token 登录态 | `Authorization: Bearer hify_xxx` |

所以 `sys_api_key.app_id` 不是「预留字段」而是**功能字段**：未绑定直接报 `6005 OPEN_API_KEY_NO_APP`（连应用都不知道，无法确定模型/提示词/知识库）。Key 只能调 `/v1/open/ping`。

**改绑应用后必须清认证缓存**：`authenticate()` 会把 `OpenApiPrincipal`（含 `appId`、`keyName`）按 key 哈希缓存 5 分钟，`ApiKeyServiceImpl.update` 因此要 `evictAuthCache`——否则换绑后最多 5 分钟仍按旧应用的模型作答。`changeStatus` / `delete` 早有此调用，`update` 是补上的。

### 6.2 协议：OpenAI 分片 + 两个扩展字段

`stream` 缺省 **false**（同 OpenAI 语义，不是本项目的「默认流式」）。请求体里 `model` 被**忽略**——用哪个模型由归属应用决定（这样调用方无法越权指定贵的模型）；`temperature` / `max_tokens` 透传。

流式帧（`SseEmitterHelper.sendData`，**无 `event:` 名**，与内部 SSE 是两套协议）：

```
data: {"id":"chatcmpl-<雪花id>","object":"chat.completion.chunk","created":1792044264,
       "model":"deepseek-chat","choices":[{"index":0,
       "delta":{"role":"assistant","content":""},"finish_reason":null}],
       "references":[],"rag_degraded":false,"rag_degrade_reason":null}

data: {"...","choices":[{"index":0,"delta":{"content":"你"},"finish_reason":null}]}
...
data: {"...","choices":[{"index":0,"delta":{},"finish_reason":"stop"}],
       "usage":{"prompt_tokens":36,"completion_tokens":27,"total_tokens":63}}

data: [DONE]
```

- 首帧带 `role`（OpenAI 客户端靠它建 assistant 消息）；`usage` 挂在收尾帧（OpenAI 只在 `include_usage` 时给，多给不破坏客户端）。
- `references` 是**扩展字段**：引用来源（顺序即 prompt 里的 `[n]` 编号），挂首帧；`rag_degraded` / `rag_degrade_reason` 表示「绑了知识库但检索失败，本轮按无 RAG 作答」。OpenAI 客户端忽略未知字段，所以同构于内部 `reference` 事件而不冲突。
- 非流式返回 `Result` 包装的 `chat.completion`，扩展字段**同名同形**（也是 snake_case），两条路径的客户端解析代码可共用。
- **流式一旦开始就只能发 error 帧**（HTTP 200 早已发出，本项目「永远 HTTP 200」）：`data: {"error":{"message":...,"type":"hify_error","code":6009}}` + `data: [DONE]`，与内部 `error` 事件同义。检索/prompt 拼装阶段的失败发生在任何 token 之前，走的也是这条路。

### 6.3 复用：把「应用解析」「RAG 解析」抽成两个共享组件

开放接口与内部对话必须**行为一致**（同应用同问题应给同样答案），所以把两段逻辑从 `ChatServiceImpl` 里抽出来单例化，两边都注入：

| 组件 | 职责 |
|---|---|
| `ChatAppResolver` | `requireEnabledApp(appId)`：应用存在/启用（`6002`）+ 已配模型（`6003`）；`ragEnabled(app)`：是否绑了知识库 |
| `ChatRagResolver` | `resolve(kbIds, query)`：检索 → token 预算裁剪 → 失败**降级**（`RagOutcome.degradeReason`，不是抛错）；`buildSources(hits)`：引用 payload |

抽出来后 `ChatServiceImpl` 反而更薄了。**降级而不是报错**是刻意的：知识库抖动不该让对话整个失败，但必须显式告诉调用方「这轮没用到资料」，不能静默变成纯模型回答。

### 6.4 两个必须记住的实现坑

1. **Controller 方法声明返回 `Object`**：`stream:true` 返回 `SseEmitter`，`false` 返回 `Result`。Spring 的 `ResponseBodyEmitterReturnValueHandler.supportsBodyType` 按**运行时类型**分派（`ServletInvocableHandlerMethod` 取实际返回值的类型），所以声明 `Object` 也能被当成 SSE 处理——**已实测**（首帧 + token 帧 + `[DONE]` 全部到达）。若声明成 `Result` 之类的具体类型，流式就退化成「把 emitter 序列化成 JSON」。
2. **OpenAI 形状的字段必须用 `Integer` 而不是 `Long`**：全局 Jackson 把 `Long`/`long` 配了 `ToStringSerializer`（前端雪花 id 防精度丢失），`created` / token 数用 `Long` 会让客户端收到**字符串** `"42"`，`openai-python` 直接解析失败。`toInt()` 这个辅助方法就是干这个的。

### 6.5 线程、记账与错误码

- **线程**：应用/模型校验在 Tomcat 线程同步做完（错误能作为正常 `Result` 返回），检索 + 上游流式丢进 `llmExecutor`；线程池满 → `6004 STREAM_BUSY`。非流式 `complete()` **故意阻塞 Tomcat 线程**直到上游返回——要在响应体里给结果，这是非流式接口的固有代价，内部工具量级可接受。
- **断连**：`sendData` 返回 false（客户端已断）→ 从 `onToken` 抛 `ClientDisconnectedException` → 适配器中断上游读取并关流，同时记一条 `FAILED / client_disconnected`。
- **记账**：仍写 `llm_call_log`，`app_id` = **API Key 归属应用**（成本按此归属，成本页能看到这部分用量），价格快照在调用当下写入。开放接口本身不写 `chat_*` 表，所以明细里没有会话可查——成本/用量页的已知口径限制对这部分同样成立。
- **错误码**：`1005` Key 无效/停用/过期（对外统一，防枚举）、`1006` 限流、`1001` 参数校验（如 `messages` 为空）、`6005` Key 未绑定应用、`6006` 非流式模型调用失败、`6009` 流式出错（error 帧）。

---

## 工作流型应用与对话的集成（`app_type = WORKFLOW`）

工作流引擎只从画布的「运行」按钮触发（调试用），终端用户没有入口。本节是两者之间的桥：启用 V1 就预留的
`app_type = WORKFLOW`，一个应用绑一个工作流定义，用户在会话里发消息 = 触发一次运行，最终输出作为回答。

### 7.1 应用类型与绑定

- `sys_app.app_type`：`CHAT`（绑模型 + 知识库，RAG 流式问答）/ `WORKFLOW`（绑一个工作流定义）。**创建后不可改**（与 `appCode` 同口径：改类型等于换一个应用）。
- `sys_app.wf_definition_id`（V11 新增）：弱关联 `wf_definition.id`。与 `model_id` / `kb_ids` 同口径——不建外键、不建索引、**服务端不校验存在性与发布状态**。理由有三：`system → workflow` 不在允许的依赖方向里（CLAUDE.md 依赖图）；工作流定义可被删除，删了不该把应用一起拦住；而且这样能解开「先建应用还是先建工作流」的顺序死结——未绑定就是发消息时 6007。
  - 不复用 `wf_definition.app_id`：那边一个定义一行 `app_id` 且不是唯一键，取出来的定义可能有多个，表达不了「这个应用绑的是哪一个」。
- `chat_message.wf_instance_id`（V11 新增）：该条回答对应的运行实例 id，前端据此打开「运行详情」。对话型应用为 NULL。

### 7.2 只允许运行已发布的工作流

**门槛只在对话入口。** 画布上的「运行」按钮必须能跑草稿（调试），所以 `WorkflowRunService#run` 不设发布门槛；终端用户的对话入口是另一回事——半成品工作流不该被真实用户触发。这道闸在 `WorkflowChatResolver#requirePublished`：

| 情况 | 结果 |
|---|---|
| 应用未绑定 `wf_definition_id`，或绑定的定义已被删除 | `6007`（定义不存在映射为「没绑」，不把 5001 透给用户） |
| 绑定的是 DRAFT | `6008` |
| 绑定的是 PUBLISHED | 放行，取 `id` / `name` / `version` |

### 7.3 入参约定

`{"message": <用户消息>, "question": <同值>, "query": <同值>}`——三别名同值，迁就画布上常见的 `{{inputs.question}}` / `{{inputs.query}}` 写法。

**不传会话历史**：工作流保持无状态。要让工作流用上历史，应在画布上自己加节点去取，而不是由对话入口隐式注入一个「历史」变量——那样画布作者看不到数据从哪来。

### 7.4 帧协议

见 §1.4 的 `meta` / `node_started` / `node_finished` / `token` 四行。要点：

- `meta` 里带 `appType:'WORKFLOW'` 与 `workflow:{definitionId,name,version}`，不单独发 `workflow_started` 帧。
- `node_started` / `node_finished` 帧**不带 `output`**：节点输出可能很大（一份检索结果就是几十 KB），要看明细走「运行详情」抽屉。
- `token` 帧只在运行成功后**一次性**给出最终答案——**不做 LLM 节点的 token 级流式**。工作流的回答来自结束节点合并的上游输出，中间任何一步都可能改写它，逐 token 透传会得到一个会被后续节点推翻的「半截答案」；代价是用户要等整张图跑完才看到字，用节点进度条补偿这个过程。
- `usage` 尽力而为：从运行输出的 `usage`（LLM 节点输出）里取，取不到不报（纯 HTTP / 代码编排的工作流没有用量可报）。

### 7.5 输出提取

`WorkflowChatResolver#extractAnswer` 的优先级：`output.text` → 输出只有一个值且是字符串 → JSON 化整个输出。

`text` 存在但是空白视为「没产出文本」（返回空串），调用方报 `6011`，此时**不做 JSON 兜底**——把 `{"text":"","sources":[...]}` 摆给用户看毫无意义。

### 7.6 取消语义

用户在对话里点「停止」= 客户端断连 → `send` 返回 false → 一次性调 `WorkflowRunService#cancel`。**对话里的停止必须真的把工作流停下来**，否则用户关掉页面后引擎仍会把整张图（含若干次 LLM 调用）跑完，白烧 token 还占着并发额度。

- `cancel` 只停止调度、不打断在途节点（见 §2.9），因此「停止」后仍可能有零散节点跑完。
- **CANCELLED 时没有半截答案**：引擎本就把 `output` 置 null，这是既定语义而非本处的取舍。
- 只有 SUCCESS 才落 assistant 消息；**客户端已断也落**——结果已产生、成本已花掉，不落等于白烧 token 且历史缺一条回答。

### 7.7 事务顺序（必须遵守）

`WorkflowRunServiceImpl#run` **自己没有事务**，`instanceService.createRunning` 会加入调用方的事务。所以「落用户消息」与「启动运行」必须分成两步：

1. `ChatTurnService#prepare`（独立 bean，`@Transactional`）：解析/新建会话 + 落用户消息 + 补写标题，返回即已提交。
2. `ChatServiceImpl#streamChat` **不带 `@Transactional`**，`prepare` 返回后才调 `run`。

反例（曾经的写法）：`streamChat` 带 `@Transactional` 并在方法内启动运行 → 引擎线程在另一个连接上看不到未提交的 `wf_instance` 行 → `markFinished` 的 CAS（`WHERE status='RUNNING'`）返回 0 → `finishInstance` 提前 return，**不广播终态也不回调监听器** → 对话侧的 emitter（`new SseEmitter(0L)`，无超时）永远挂着，实例在库里烂成 RUNNING。`start→end` 这种图毫秒级跑完，这不是理论竞态。

### 7.8 为什么用进程内监听器而不是订阅 SSE 注册表

`WorkflowSseRegistry.subscribe` 只提供「返回一个自己的 SseEmitter」的用法，没有回调式订阅；而且事件从提交那一刻就可能广播，监听器必须**先于提交**就位才不丢帧（与「`WorkflowRunRegistry` 注册必须先于提交」是同一条竞态）。于是加了 `WorkflowRunListener`（`onNodeStarted` / `onNodeFinished` / `onInstanceFinished`），随 `WorkflowRunService#run` 的 3 参重载传入、挂在 `ExecutionRun` 上（构造器参数而非 setter，让「提交前必须就位」由编译期保证）。

回调跑在**引擎线程**上，必须快速返回、不得抛异常（引擎 `try/catch` 兜住并记 WARN——旁路观察者出错不能把一次成功的运行判死）。

**「实例终态 ⟹ 监听器必收到 `onInstanceFinished`」是对话侧敢用无超时 emitter 的前提**，为此顺手修了一个既有引擎缺陷：`ExecutionRun#run` 的协调器循环原来可能在 `finalizeInstance()` 之前抛异常（分支节点输出缺 `caseIndex` 时 `branchCaseIndex` 抛 `WorkflowException`），既不 `markFinished` 也不广播终态，实例永远 RUNNING。现在循环体用 `try/catch/finally` 兜住，任何路径都走到终态。

### 7.9 明确不做的事

- **不做 LLM 节点的 token 级流式**（理由见 §7.4）。
- **不传会话历史**（理由见 §7.3）。
- **开放接口 `/v1/open/chat/completions` 不支持工作流型应用**：OpenAI 兼容协议假定的是逐 token 的 chat completion，而工作流的回答要等整张图跑完才产出，且没有多轮 `messages` 的语义。硬塞进来会得到一个「看起来能用、实际语义全错」的接口，所以明确报 `6012`。

### 7.10 错误码

| 码 | 含义 |
|---|---|
| `6007` | 应用未绑定工作流（含绑定的定义已被删除） |
| `6008` | 绑定的工作流未发布 |
| `6010` | 工作流运行失败（含提交失败、实例 FAILED/CANCELLED；提交阶段**透传原始文案**，如「已达上限 20，请稍后重试」） |
| `6011` | 运行成功但未产出文本输出 |
| `6012` | 开放接口不支持工作流型应用 |

---

## 附：三个难点与模块落位对照

| 难点 | 主要模块 | 关键类/表 |
|---|---|---|
| LLM 流式 SSE | llm + chat + framework | `LlmClient` / `OpenAiCompatibleClient` / `SseEvent` / `llm_call_log` |
| 工作流引擎 | workflow | `WorkflowExecutor` / `WorkflowNode` / `ExecutionContext` / `wf_definition` `wf_instance` `wf_node_exec` |
| RAG 质量 | knowledge | `ChunkingStrategy` / `retrieve()` / `kb_segment` / `chat_message_reference` |
