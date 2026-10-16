package com.hify.workflow.enums;

/**
 * 工作流节点类型（9 种）。
 *
 * <p>{@link #type()} 是画布 {@code graph_json} 里 {@code nodes[].type} 的取值，也是节点处理器
 * 的注册键。新增节点类型时三处要同步：本枚举、前端 {@code nodeMeta.ts}、{@code NodeConfigPanel.vue}。</p>
 */
public enum WorkflowNodeTypeEnum {

    /** 开始：工作流入口，输出即运行入参 */
    START("start"),

    /** 结束：工作流出口，输出即实例的运行结果 */
    END("end"),

    /** 大模型调用 */
    LLM("llm"),

    /** 知识库检索 */
    KNOWLEDGE_RETRIEVAL("knowledge_retrieval"),

    /** 条件分支：按表达式选一条出边 */
    BRANCH("branch"),

    /** 变量聚合：把上游输出按模板拼成文本 */
    AGGREGATE("aggregate"),

    /** HTTP 请求 */
    HTTP("http"),

    /** 代码执行（MVP 仅支持 SpEL 表达式） */
    CODE("code"),

    /** MCP 工具：调用已接入的外部 MCP 服务器上的工具 */
    MCP("mcp");

    private final String type;

    WorkflowNodeTypeEnum(String type) {
        this.type = type;
    }

    public String type() {
        return type;
    }

    /** 按画布上的 type 字符串查找；未知类型返回 {@code null}（由调用方决定报错文案） */
    public static WorkflowNodeTypeEnum of(String type) {
        for (WorkflowNodeTypeEnum item : values()) {
            if (item.type.equals(type)) {
                return item;
            }
        }
        return null;
    }
}
