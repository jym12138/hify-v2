package com.hify.workflow.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Map;

/**
 * 更新工作流入参（全量更新 name；graphJson / status 不传则保持原值）。
 *
 * <p>{@code graphJson} 传了且与现存不同才落库并把修订号 +1，避免只改名的请求也涨版本号。</p>
 */
@Data
public class WorkflowDefinitionUpdateRequest {

    /** 工作流名称 */
    @NotBlank(message = "工作流名称不能为空")
    @Size(max = 128, message = "工作流名称最长 128 字符")
    private String name;

    /** 画布定义：{"nodes":[...],"edges":[...]}，不传则保持原图不变 */
    private Map<String, Object> graphJson;

    /** 状态：DRAFT / PUBLISHED，不传则保持原状态 */
    private String status;
}
