package com.hify.system.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 创建应用入参。
 *
 * <p>{@code appType} 可空，缺省 CHAT；创建后不可改（与 appCode 同口径，改类型等于换一个应用）。</p>
 */
@Data
public class AppCreateRequest {

    /** 应用唯一编码（创建后不可改；字母开头，字母/数字/中划线，2-64 位，开放接口路由用） */
    @NotBlank(message = "应用编码不能为空")
    @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9-]{1,63}$", message = "应用编码须以字母开头，仅含字母/数字/中划线，2-64 位")
    private String appCode;

    /** 应用名称 */
    @NotBlank(message = "应用名称不能为空")
    @Size(max = 64, message = "应用名称最长 64 字符")
    private String name;

    /** 描述 */
    @Size(max = 512, message = "描述最长 512 字符")
    private String description;

    /** 应用类型（可空，缺省 CHAT）：CHAT / WORKFLOW；创建后不可改 */
    private String appType;

    /** 绑定对话模型 id（llm_model.id 字符串；可空 = 未配置，对话不可用） */
    private String modelId;

    /** 系统提示词模板（可空；RAG 拼 prompt 用） */
    @Size(max = 8000, message = "提示词模板最长 8000 字符")
    private String promptTemplate;

    /** 绑定的知识库 id 数组（弱关联，不校验存在性；可空 = 不启用 RAG） */
    @Size(max = 20, message = "最多绑定 20 个知识库")
    private List<Long> kbIds;

    /** 绑定的工作流定义 id（仅 appType=WORKFLOW 时有意义；弱关联，不校验存在性与发布状态，可空） */
    private Long wfDefinitionId;
}
