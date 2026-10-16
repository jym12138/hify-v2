package com.hify.system.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 更新应用入参（appCode 与 appType 创建后不可改——改类型等于换一个应用）。
 */
@Data
public class AppUpdateRequest {

    /** 应用名称 */
    @NotBlank(message = "应用名称不能为空")
    @Size(max = 64, message = "应用名称最长 64 字符")
    private String name;

    /** 描述 */
    @Size(max = 512, message = "描述最长 512 字符")
    private String description;

    /** 绑定对话模型 id（llm_model.id 字符串；可空 = 未配置，对话不可用） */
    private String modelId;

    /** 系统提示词模板（可空） */
    @Size(max = 8000, message = "提示词模板最长 8000 字符")
    private String promptTemplate;

    /** 绑定的知识库 id 数组（可空 = 不启用 RAG） */
    @Size(max = 20, message = "最多绑定 20 个知识库")
    private List<Long> kbIds;

    /** 绑定的工作流定义 id（仅 appType=WORKFLOW 时有意义；弱关联，不校验存在性与发布状态，可空 = 解绑） */
    private Long wfDefinitionId;
}
