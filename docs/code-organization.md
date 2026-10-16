# 代码组织与编码规范（AI 可执行版）

> 适用范围：`backend/` 下所有 Maven 模块。**写任何代码前必须先读本文件**，逐条遵守，不得凭感觉发挥。
> 模块划分与依赖图见 `CLAUDE.md`「代码组织（多模块划分）」节。ORM 为 **MyBatis-Plus**（`mybatis-plus-spring-boot3-starter`）。

## 0. 根包与包名映射

所有 Java 类的根包为 `com.hify`。Maven 模块名去掉 `hify-module-` / `hify-` 前缀后映射为子包名：

| Maven 模块 | Java 根包 | 数据库表前缀 |
|---|---|---|
| hify-common | `com.hify.common` | — |
| hify-framework | `com.hify.framework` | — |
| hify-app | `com.hify`（启动类所在） | — |
| hify-module-system | `com.hify.system` | `sys_` |
| hify-module-llm | `com.hify.llm` | `llm_` |
| hify-module-knowledge | `com.hify.knowledge` | `kb_` |
| hify-module-mcp | `com.hify.mcp` | `mcp_` |
| hify-module-workflow | `com.hify.workflow` | `wf_` |
| hify-module-chat | `com.hify.chat` | `chat_` |
| hify-module-cost | `com.hify.cost` | `cost_` |
| hify-module-audit | `com.hify.audit` | `audit_` |

表名规则：`{前缀}{实体名转下划线蛇形}`，如 `com.hify.knowledge.domain.Document` → 表 `kb_document`，`DocumentSegment` → `kb_document_segment`。

## 1. 模块内分层（固定 6 层）

每个业务模块内部固定如下包结构，**不得新增层**：

```
com.hify.{module}
├── controller/                 # 表现层：仅处理 HTTP
├── service/                    # 业务接口（对外唯一入口）
│   └── impl/                   # 业务实现
├── mapper/                     # 数据访问（MyBatis-Plus）
├── domain/                     # 实体（与表 1:1）
├── dto/
│   ├── request/                # 入参：Query / CreateRequest / UpdateRequest / Command
│   └── response/               # 出参：VO
└── enums/                      # 模块内枚举
```

`hify-common`、`hify-framework`、`hify-app` 不套用上述业务分层，它们按自身职责组织（见 1.3）。

### 1.1 各层职责边界（必须遵守）

#### controller —— 表现层

**只能做**：
- 用 `@RestController` + `@RequestMapping` 接收请求、绑定参数。
- 用 `@Valid` 触发入参校验（校验规则写在 dto.request 的 jakarta 注解上）。
- 调用一个或多个 service 方法，把结果包进 `Result<T>` 返回。
- 方法返回类型一律 `Result<T>`（或 `Result<Void>`）。

**禁止**：
- 写任何业务逻辑、if 分支业务规则、循环处理。
- 直接调用 mapper 或 domain 实体方法。
- 用 try-catch 吞异常（异常交给全局异常处理器）。
- 直接引用 `HttpServletRequest` / `HttpServletResponse` / `HttpSession`（鉴权走 sa-token 工具类 `StpUtil`，不读 request）。
- 返回裸对象、`Map`、`domain` 实体。

#### service（接口 + impl）—— 业务层

接口**只能做**：声明业务能力签名。入参用 `dto.request`，出参用 `dto.response`（或基本类型 / `void` / `PageResult<VO>`）。

实现**只能做**：
- 承载全部业务逻辑与编排。
- 继承 MyBatis-Plus 的 `ServiceImpl<XxxMapper, Xxx>`。
- 需要写多张表时加 `@Transactional(rollbackFor = Exception.class)`。
- 用 `LambdaQueryWrapper` / `LambdaUpdateWrapper` 组装条件。

**禁止**：
- import `controller` 层、构造 `Result`（Result 是 controller 概念）。
- 读 HTTP 上下文、`HttpServletRequest`。
- 把 `domain` 实体直接作为返回值抛给 controller（必须先转 VO）。

#### mapper —— 数据访问层

**只能做**：
- `public interface XxxMapper extends BaseMapper<Xxx>`。
- 复杂 SQL 写在 `resources/mapper/{module}/XxxMapper.xml`，`namespace` 与接口全限定名一致。

**禁止**：任何业务逻辑、业务 if 判断。Mapper 方法入参只能是 `domain` 实体、`Wrapper` 或基本类型，**禁止传 dto**。

#### domain —— 实体层

**只能做**：
- 与表 1:1 映射，用 MyBatis-Plus 注解：`@TableName("表名")`、`@TableId(type = IdType.ASSIGN_ID)`、`@TableLogic`。
- 公共字段继承 `com.hify.common.domain.BaseEntity`。
- 用 Lombok `@Data`。

**禁止**：放业务逻辑 / 有副作用的方法；直接被 controller 返回。

#### dto —— 数据传输层

- `request`：命名 `XxxQuery`（分页/过滤）、`XxxCreateRequest`、`XxxUpdateRequest`、`XxxCommand`（其他命令）。带 jakarta validation 校验注解。
- `response`：命名 `XxxVO`。只读展示；VO 只允许包含基本类型、`LocalDateTime`、其他 VO、枚举，**禁止嵌套 domain 实体**。

#### enums —— 枚举层

- 模块内枚举放这里，命名 `XxxEnum`。
- 存库一律用枚举 `name()` 字符串（`@TableField` 存字符串），禁止数字魔法值。

### 1.2 依赖注入规范

- 构造器注入：类上加 Lombok `@RequiredArgsConstructor`，依赖字段声明为 `private final XxxService xxxService;`。
- **禁止** `@Autowired` 字段注入。

### 1.3 三个非业务模块的职责

| 模块 | 允许的包 | 职责 |
|---|---|---|
| hify-common | `result` `exception` `domain` `enums` `constant` `util` | `Result`、`BizException`、`BaseEntity`、共享枚举/常量/工具 |
| hify-framework | `config` `web` `log` `sse` `security` `handler` `storage` `util` | MyBatis-Plus/Redis/@Async/sa-token 配置、`GlobalExceptionHandler`、trace_id 日志、SSE 封装、`MetaObjectHandler` 自动填充、文件存储抽象（`FileStorage`，首版本地磁盘）、框架级工具 |
| hify-app | 根包 + `config` | 启动类 `@SpringBootApplication(scanBasePackages="com.hify")`、`application.yml`、WebMvc 装配；**不放任何业务代码** |

## 2. 命名规范（精确，逐字遵守）

| 类型 | 命名规则 | 示例 |
|---|---|---|
| Controller | `XxxController` | `DocumentController` |
| Service 接口 | `XxxService` | `DocumentService` |
| Service 实现 | `XxxServiceImpl`（必须在 `service/impl` 包下） | `DocumentServiceImpl` |
| Mapper | `XxxMapper` | `DocumentMapper` |
| 实体 | `Xxx`（无后缀） | `Document`、`DocumentSegment` |
| 入参 | `XxxCreateRequest` / `XxxUpdateRequest` / `XxxQuery` / `XxxCommand` | `DocumentCreateRequest` |
| 出参 | `XxxVO` | `DocumentVO` |
| 枚举 | `XxxEnum` | `DocumentStatusEnum` |
| Mapper XML | `resources/mapper/{module}/XxxMapper.xml` | `resources/mapper/knowledge/DocumentMapper.xml` |
| URL | `/api/v1/{模块名}/{资源复数}` | `/api/v1/knowledge/documents` |

## 3. 跨模块调用规则（必须遵守）

1. **只允许 import 目标模块的 `service` 接口 和 `dto`**。禁止 import 目标模块的 `controller`、`mapper`、`domain`、`service.impl`、`enums`。
2. **依赖方向必须符合 CLAUDE.md 的依赖图**（common ← framework ← 叶子 ← 组合 ← app），禁止反向、禁止成环。
3. 跨模块调用一律通过 **Spring 注入 service 接口**；禁止 new、反射、HTTP 自调用。
4. 模块对外只暴露「被其他模块需要的 service 方法」；内部辅助方法放 impl 私有，不放接口。
5. 禁止跨模块穿透：A 依赖 B，B 内部自行依赖 C；A 不得绕过 B 直接依赖 C（除非依赖图明确允许 A→C）。
6. **事务不跨模块**：被调方自己管理自己的事务；跨模块调用不做 `@Transactional` 传播嵌套（不用 REQUIRES_NEW，除非明确需求）。
7. 需要共享的枚举/常量/工具上提到 `hify-common`，禁止业务模块之间互相依赖对方枚举。

## 4. MyBatis-Plus 与数据库约定

- **主键**：`bigint`，`@TableId(type = IdType.ASSIGN_ID)`（雪花）。
- **公共字段**（`BaseEntity`）：`id`、`create_time`、`update_time`、`deleted`。`create_time`/`update_time` 由 `MetaObjectHandler` 自动填充（`FieldFill.INSERT` / `INSERT_UPDATE`）；`deleted` 用 `@TableLogic`（Integer，0 未删 1 已删）。
- **时间类型**：`LocalDateTime`，JSON 序列化统一 `yyyy-MM-dd HH:mm:ss`。
- **分页**：service 返回 `PageResult<XxxVO>`（内部用 `Page<Xxx>` 查实体后转 `PageResult`），**禁止把 `Page<Xxx>` 实体页直接抛给 controller**。
- **Mapper 扫描**：框架里配一次 `@MapperScan("com.hify.**.mapper")`，Mapper 接口上**不需要**再写 `@Mapper`。
- 简单查询条件在 service 里用 `LambdaQueryWrapper` 组装；**禁止在 controller 里写 wrapper**。

## 5. 返回 / 异常 / 事务

- 统一返回 `com.hify.common.result.Result<T>`：`code`（Integer，成功 `200`）、`message`、`data`。
  - 成功：`Result.ok(data)`；失败：`Result.fail(errorCode, message)`。
- 业务异常抛 `com.hify.common.exception.BizException`（携带 Integer errorCode）；controller 不 try-catch，由 `com.hify.framework.web.GlobalExceptionHandler` 统一转 `Result`。
- 校验失败：全局处理器捕获 `MethodArgumentNotValidException`，返回 `1001` + 第一条错误信息。
- **事务只在 `service.impl`** 加；写多表必须加 `@Transactional(rollbackFor = Exception.class)`，只读方法不加。
- **异步任务**（`@Async`）方法内不开启事务；异步任务内部需要写库时自行开新事务。

## 6. 垂直切片完整示例（以 `hify-module-knowledge` 的 Document 为例）

以下为可直接照抄的骨架，覆盖全部 6 层。新功能严格按此模板写。

### 6.1 common：BaseEntity

```java
package com.hify.common.domain;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
public abstract class BaseEntity implements Serializable {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @TableLogic
    @TableField("deleted")
    private Integer deleted;
}
```

### 6.2 common：Result

```java
package com.hify.common.result;

import lombok.Data;

@Data
public class Result<T> {

    private Integer code;
    private String message;
    private T data;

    public static <T> Result<T> ok(T data) {
        Result<T> r = new Result<>();
        r.code = 200;
        r.message = "success";
        r.data = data;
        return r;
    }

    public static <T> Result<T> ok() {
        return ok(null);
    }

    public static <T> Result<T> fail(Integer code, String message) {
        Result<T> r = new Result<>();
        r.code = code;
        r.message = message;
        return r;
    }
}
```

### 6.3 common：BizException

```java
package com.hify.common.exception;

import lombok.Getter;

@Getter
public class BizException extends RuntimeException {

    private final Integer errorCode;

    public BizException(Integer errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
```

### 6.4 domain：Document

```java
package com.hify.knowledge.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kb_document")
public class Document extends BaseEntity {

    /** 所属知识库ID */
    private Long kbId;

    /** 文档名 */
    private String name;

    /** 解析状态（存枚举 name）：PENDING/PROCESSING/SUCCESS/FAILED */
    private String status;
}
```

### 6.5 mapper：DocumentMapper

```java
package com.hify.knowledge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hify.knowledge.domain.Document;

public interface DocumentMapper extends BaseMapper<Document> {
}
```

### 6.6 enums：DocumentStatusEnum

```java
package com.hify.knowledge.enums;

public enum DocumentStatusEnum {
    PENDING, PROCESSING, SUCCESS, FAILED;
}
```

### 6.7 dto.request：DocumentCreateRequest

```java
package com.hify.knowledge.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class DocumentCreateRequest {

    @NotNull(message = "知识库ID不能为空")
    private Long kbId;

    @NotBlank(message = "文档名不能为空")
    private String name;
}
```

### 6.8 dto.response：DocumentVO

```java
package com.hify.knowledge.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class DocumentVO {

    private Long id;
    private Long kbId;
    private String name;
    private String status;
    private LocalDateTime createTime;
}
```

### 6.9 service：DocumentService

```java
package com.hify.knowledge.service;

import com.hify.knowledge.dto.request.DocumentCreateRequest;
import com.hify.knowledge.dto.response.DocumentVO;

public interface DocumentService {

    /** 创建文档（登记元数据，解析走异步任务），返回文档ID */
    Long create(DocumentCreateRequest request);

    /** 查询文档详情 */
    DocumentVO getDetail(Long id);
}
```

### 6.10 service.impl：DocumentServiceImpl

```java
package com.hify.knowledge.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.exception.BizException;
import com.hify.knowledge.domain.Document;
import com.hify.knowledge.dto.request.DocumentCreateRequest;
import com.hify.knowledge.dto.response.DocumentVO;
import com.hify.knowledge.enums.DocumentStatusEnum;
import com.hify.knowledge.mapper.DocumentMapper;
import com.hify.knowledge.service.DocumentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DocumentServiceImpl extends ServiceImpl<DocumentMapper, Document> implements DocumentService {

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(DocumentCreateRequest request) {
        Document doc = new Document();
        doc.setKbId(request.getKbId());
        doc.setName(request.getName());
        doc.setStatus(DocumentStatusEnum.PENDING.name());
        save(doc);
        // TODO: 触发异步解析任务（@Async + DB 状态表）
        return doc.getId();
    }

    @Override
    public DocumentVO getDetail(Long id) {
        Document doc = getById(id);
        if (doc == null) {
            throw new BizException(4001, "文档不存在");
        }
        return toVO(doc);
    }

    /** 实体转 VO（私有，禁止散落到别处；量多时改用 MapStruct） */
    private DocumentVO toVO(Document doc) {
        DocumentVO vo = new DocumentVO();
        vo.setId(doc.getId());
        vo.setKbId(doc.getKbId());
        vo.setName(doc.getName());
        vo.setStatus(doc.getStatus());
        vo.setCreateTime(doc.getCreateTime());
        return vo;
    }
}
```

### 6.11 controller：DocumentController

```java
package com.hify.knowledge.controller;

import com.hify.common.result.Result;
import com.hify.knowledge.dto.request.DocumentCreateRequest;
import com.hify.knowledge.dto.response.DocumentVO;
import com.hify.knowledge.service.DocumentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/knowledge/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;

    @PostMapping
    public Result<Long> create(@Valid @RequestBody DocumentCreateRequest request) {
        return Result.ok(documentService.create(request));
    }

    @GetMapping("/{id}")
    public Result<DocumentVO> getDetail(@PathVariable Long id) {
        return Result.ok(documentService.getDetail(id));
    }
}
```

## 7. 易错点清单（写代码前自查）

1. **Service 方法名不得与 MyBatis-Plus `IService` 内置方法同名**：`getById` `save` `updateById` `removeById` `list` `page` `count` 等。示例中详情方法用 `getDetail` 而非 `getById`，否则签名冲突。
2. **实体布尔字段**：用包装类型 `Boolean`，字段名不以 `is` 开头（避免 Lombok `@Data` 生成的 `isXxx()` 与 MyBatis-Plus 反射冲突）。逻辑删除字段 `deleted` 用 `Integer`。
3. **domain 不得出 service 层**：controller 拿到的永远是 VO，不是实体。
4. **Mapper 入参禁止 dto**：查询条件在 service 里从 dto 转成 wrapper。
5. **跨模块只能注入 service 接口 + 引 dto**，其余包一律视为模块私有。
6. **异步任务内部不继承外层事务**，需要写库时内部自行开事务。
7. **URL 用 `/api/v1/` + 模块前缀 + 复数资源名**：`/api/v1/knowledge/documents`，不要 `/api/kb/doc`。

---

## 8. 接口规范（RESTful 约定）

> 所有 HTTP 接口统一遵守本节。hify 为多模块应用，URL 在通用规则 `/api/v1/{资源复数名}` 之上再加模块前缀：`/api/v1/{模块名}/{资源复数名}`。

### 8.1 路径

RESTful 风格，资源名一律复数，非 CRUD 操作用「资源 + 动词」子路径：

```
GET    /api/v1/{模块名}/{资源复数名}                       # 列表（分页）
POST   /api/v1/{模块名}/{资源复数名}                       # 创建
GET    /api/v1/{模块名}/{资源复数名}/{id}                  # 详情
PUT    /api/v1/{模块名}/{资源复数名}/{id}                  # 更新
DELETE /api/v1/{模块名}/{资源复数名}/{id}                  # 删除
POST   /api/v1/{模块名}/{资源复数名}/{id}/test-connection  # 非 CRUD 操作用动词
```

### 8.2 统一响应

所有接口返回 `Result<T>`（`com.hify.common.result.Result`）：

```json
{ "code": 200, "message": "success", "data": { } }
```

- `code`：`Integer`，`200` 成功，非 `200` 为错误码（见 8.5）。
- `message`：提示信息，成功固定 `"success"`，失败为错误描述。
- `data`：业务数据，无数据时为 `null`。
- 流式接口（SSE）例外：直接返回 `SseEmitter`，不走 `Result` 包装。

### 8.3 分页

- 请求：`page`（从 1 开始）、`pageSize`（默认 20，最大 100）。
- 响应：`Result<PageResult<T>>`，`PageResult`（`com.hify.common.result.PageResult`）字段：`list`、`total`、`page`、`pageSize`。
- 空页返回 `list: []`、`total: 0`。

### 8.4 空值约定

- 列表字段空时返回 `[]`，不返回 `null`。
- 字符串字段空时返回 `""`，不返回 `null`。
- 对象不存在时返回 `null`。

### 8.5 错误码

四位数字，按模块分段：

| 区间 | 模块 |
|---|---|
| 1000-1999 | 通用 |
| 2000-2999 | 系统（system） |
| 3000-3999 | 模型接入（llm） |
| 4000-4999 | 知识库（knowledge） |
| 5000-5999 | 工作流（workflow） |
| 6000-6999 | 对话（chat） |
| 7000-7999 | 成本（cost） |
| 8000-8999 | 审计（audit） |
| 9000-9999 | MCP 工具接入（mcp） |

- 业务异常抛 `BizException(Integer errorCode, String message)`，由全局异常处理器统一转 `Result`。
- 校验失败统一返回 `1001`（参数校验错误）。

### 8.6 规范示例

```
GET /api/v1/llm/providers
  描述：分页查询模型提供商列表
  参数：page, pageSize, name(可选，模糊搜索)
  响应：Result<PageResult<ProviderVO>>

POST /api/v1/llm/providers
  描述：创建模型提供商
  请求体：ProviderCreateRequest { name, type, apiKey, baseUrl }
  响应：Result<Long>

DELETE /api/v1/llm/providers/{id}
  描述：删除模型提供商（需检查是否有应用/工作流在使用）
  响应：Result<Void>

POST /api/v1/llm/providers/{id}/test-connection
  描述：测试连通性（优先用名下模型实打实发一次最小请求：EMBEDDING 优先、其次 CHAT；名下无模型才退回 GET /models）
  响应：Result<ConnectionTestVO> { success, latencyMs, errorCode, errorMessage, probeTarget }
```

---

## 9. 通用 Java 编码规范（命名 / 异常 / 日志 / 并发）

> 本节补「通用 Java 规范」，与 §2 命名表、§5 返回/异常/事务 不重复；冲突时以 §2/§5 为准。每条为硬性约束。

### 9.1 命名

1. **命名风格**：类名/接口名 UpperCamelCase，方法名、参数、局部变量 lowerCamelCase，常量（`static final`）UPPER_SNAKE_CASE（`MAX_UPLOAD_SIZE`）。禁止以下划线或 `$` 开头/结尾。
2. **语义化、不缩写**：用完整英文单词，公认缩写除外（`Id/DTO/VO/URL/API/SSE`）；禁止 `a1`、`b2`、`tmp`、`data1` 这类无意义命名。
3. **抽象类/异常类/测试类后缀**：抽象类 `Abstract`/`Base` 开头，异常类 `Exception` 结尾，测试类 `Test` 结尾（实体/枚举后缀见 §2 命名表，`BaseEntity` 见 §6.1）。
4. **方法名动宾结构**：动词+名词（如 `getDetail`、`create`），禁止纯名词方法名（getter/setter 例外）；数组声明统一 `String[] args`，禁止 `String args[]`。

### 9.2 异常处理

1. **不吞异常**：catch 后必须处理——记日志（带堆栈）或重新抛出；禁止空 catch 块、禁止 catch 后只 `return null`/空对象掩盖错误。
2. **不 catch Throwable**：只 catch 具体异常或 `Exception`；禁止 catch `Throwable` / `Error`（会吞掉 OOM 等致命错误）。
3. **事务方法 catch 后必须 rethrow**：`@Transactional` 方法内 catch 了异常却不抛出，事务不回滚、数据不一致；要回滚就别吞。
4. **finally 禁止 return/throw**：`finally` 里 return 或抛异常会吞掉 try 的返回值和原始异常，禁止。
5. **异常消息带现场、资源用 try-with-resources**：抛 `BizException` 时 message 携带关键参数（`"文档不存在: id=" + id`）；IO/流/连接等 `AutoCloseable` 资源用 try-with-resources 关闭，禁止 finally 手动 close。

### 9.3 日志

1. **用 `@Slf4j`（SLF4J + Logback）**：禁止 `System.out` / `System.err`、禁止直接依赖 Log4j 等其他实现打印。
2. **占位符而非字符串拼接**：`log.info("user {} login", userId)`，禁止 `"user " + userId + " login"`；生产环境禁止 debug 级日志（即使关闭，拼接/计算仍会执行）。
3. **error 必带异常对象**：`log.error("xxx failed", e)`，把异常作为最后一个参数；禁止 `log.error("xxx failed, {}", e.getMessage())` 只打 message 丢堆栈。
4. **敏感信息脱敏**：API Key、token、密码、身份证、手机号等不得原样入日志，打印前掩码（如 `sk-****1234`）。
5. **关键操作记 info、trace_id 交给框架**：创建/删除/调用 LLM 等重要操作必须记 info 日志（含关键参数，可复现现场）；trace_id 由框架统一注入，业务日志不要自造 requestId。

### 9.4 并发

1. **禁止显式 new Thread**：线程一律由线程池提供（`@Async` + 框架线程池）；禁止业务代码 `new Thread` / `new Runnable`。
2. **禁止 Executors 建池**：`Executors.newFixedThreadPool / newCachedThreadPool` 默认无界队列/上限易 OOM，必须用显式 `ThreadPoolExecutor` 指定 core/max/队列/拒绝策略；线程池统一在 `hify-framework` 配置。
3. **线程不安全类不进并发场景**：`SimpleDateFormat`、`HashMap` 多线程不安全；时间格式化用 `DateTimeFormatter`，并发 Map 用 `ConcurrentHashMap`。
4. **共享可变变量写必须同步**：`count++` 非原子、普通 boolean 可见性无保证；用 `AtomicInteger` / `volatile` / 锁；双重检查锁单例的实例字段必须 `volatile`。
5. **锁正确释放、避免死锁**：`Lock.unlock()` 放 finally；多把锁按固定顺序获取；锁内禁止耗时 IO、远程调用、嵌套锁。
