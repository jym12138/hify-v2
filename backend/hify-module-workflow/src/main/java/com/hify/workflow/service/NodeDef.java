package com.hify.workflow.service;

import java.util.Map;

/**
 * 运行时节点定义（从 graph_json 解析而来）。
 *
 * @param id     节点 id，画布上可读的短 id（如 {@code llm_1}），也是变量引用里的键
 * @param type   节点类型（{@code WorkflowNodeTypeEnum.type()}）
 * @param config 节点配置，取自画布的 {@code properties.config}（变量未解析）
 * @param text   画布上显示的节点文字（仅用于日志/报错，可为空）
 */
public record NodeDef(String id, String type, Map<String, Object> config, String text) {
}
