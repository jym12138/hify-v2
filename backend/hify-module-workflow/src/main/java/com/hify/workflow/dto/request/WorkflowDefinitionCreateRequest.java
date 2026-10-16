package com.hify.workflow.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Map;

/**
 * 创建工作流入参。
 *
 * <p>新建一律为 DRAFT、修订号 1；{@code graphJson} 不传则落一份空画布
 * （{@code {"nodes":[],"edges":[]}}），前端画布无需处理 null。</p>
 */
@Data
public class WorkflowDefinitionCreateRequest {

    /** 归属应用（sys_app.id，弱关联不校验存在性） */
    @NotNull(message = "应用ID不能为空")
    private Long appId;

    /** 工作流名称 */
    @NotBlank(message = "工作流名称不能为空")
    @Size(max = 128, message = "工作流名称最长 128 字符")
    private String name;

    /** 画布定义：{"nodes":[...],"edges":[...]}，不传则建空画布 */
    private Map<String, Object> graphJson;
}
