package com.hify.workflow.dto.request;

import lombok.Data;

import java.util.Map;

/**
 * 触发工作流运行入参。
 *
 * <p>入参是<b>自由 JSON</b>：不做 schema 校验（画布的 start 节点也没有变量定义），
 * 具体用哪些键由工作流自己的 {@code {{inputs.xxx}}} 引用决定。因此这里不写 {@code @NotNull}，
 * 空对象是合法的（{@code start→end} 直连图就靠它跑）。</p>
 */
@Data
public class WorkflowRunRequest {

    /** 运行入参；不传等同空对象 */
    private Map<String, Object> inputs;
}
