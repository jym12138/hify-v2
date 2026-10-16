package com.hify.system.dto.response;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 应用出参（列表/更新用；不含大字段 promptTemplate）。
 */
@Data
public class AppVO {

    /** 应用 id */
    private Long id;

    /** 应用唯一编码 */
    private String appCode;

    /** 应用名称 */
    private String name;

    /** 描述 */
    private String description;

    /** 应用类型：CHAT（对话型）/ WORKFLOW（工作流型） */
    private String appType;

    /** 绑定对话模型 id（字符串弱关联 llm_model.id） */
    private String modelId;

    /** 绑定模型展示名（模型被删除后为空） */
    private String modelName;

    /** 绑定的知识库 id 数组（空 = 不启用 RAG） */
    private List<Long> kbIds;

    /** 绑定的工作流定义 id（仅 appType=WORKFLOW 时有意义，空 = 未绑定） */
    private Long wfDefinitionId;

    /** 状态：ENABLED / DISABLED */
    private String status;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;
}
