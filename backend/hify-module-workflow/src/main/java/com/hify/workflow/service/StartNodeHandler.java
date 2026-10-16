package com.hify.workflow.service;

import com.hify.workflow.enums.WorkflowNodeTypeEnum;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 开始节点：输出即运行入参本身。
 *
 * <p>引擎在建图时就把入参放进了 {@code outputs[开始节点id]}，这里再返回一次是为了让「节点输出」
 * 的语义自洽——{@code {{outputs['start_1'].question}}} 与 {@code {{inputs.question}}} 等价。</p>
 */
@Component
public class StartNodeHandler implements WorkflowNodeHandler {

    @Override
    public String type() {
        return WorkflowNodeTypeEnum.START.type();
    }

    @Override
    public Map<String, Object> execute(NodeExecutionContext context) {
        return context.inputs();
    }
}
