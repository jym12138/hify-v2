package com.hify.workflow.service;

import com.hify.workflow.enums.WorkflowNodeTypeEnum;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 变量聚合节点：把上游输出按模板拼成一段文本。
 *
 * <p>配置（画布 {@code properties.config}）：{@code template}，形如
 * {@code 背景：{{outputs['kb_1'].text}}\n问题：{{inputs.question}}}。</p>
 *
 * <p>输出：{@code {text}}。</p>
 *
 * <p><b>本节点几乎不需要逻辑</b>：模板里的 {@code {{ }}} 由引擎在进入处理器之前就解析完了
 * （见 {@code ExecutionRun#resolveConfig}），这里拿到的 {@code template} 已经是拼好的文本。
 * 刻意不在这里再解析一次——重复解析会让「模板里恰好包含 {@code {{ }} 字面量」的场景出错。</p>
 */
@Slf4j
@Component
public class AggregateNodeHandler implements WorkflowNodeHandler {

    @Override
    public String type() {
        return WorkflowNodeTypeEnum.AGGREGATE.type();
    }

    @Override
    public Map<String, Object> execute(NodeExecutionContext context) {
        Object template = context.config().get("template");
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("text", template == null ? "" : String.valueOf(template));
        return output;
    }
}
