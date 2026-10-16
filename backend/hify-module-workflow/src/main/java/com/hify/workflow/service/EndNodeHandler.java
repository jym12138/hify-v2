package com.hify.workflow.service;

import com.hify.workflow.enums.WorkflowNodeTypeEnum;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 结束节点：输出 = 直接上游节点的输出合并，也就是本次运行的运行结果。
 *
 * <p>只有一个上游时，合并结果与该上游的输出逐键相同（等价于「直接取上游输出」）；
 * 分支汇合到同一个结束节点时，只有实际走过的那条腿有输出，合并结果自然就是它。</p>
 */
@Component
public class EndNodeHandler implements WorkflowNodeHandler {

    @Override
    public String type() {
        return WorkflowNodeTypeEnum.END.type();
    }

    @Override
    public Map<String, Object> execute(NodeExecutionContext context) {
        return context.upstreamOutputs();
    }
}
