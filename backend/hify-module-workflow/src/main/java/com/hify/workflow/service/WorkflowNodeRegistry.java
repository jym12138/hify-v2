package com.hify.workflow.service;

import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowNodeTypeEnum;
import com.hify.workflow.exception.WorkflowException;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 节点处理器注册表：按 {@link WorkflowNodeHandler#type()} 装配全部实现。
 *
 * <p>启动时校验「8 种 P0 节点类型全部有实现」——缺一个就启动失败，避免跑到一半才发现某类节点没人处理。
 * 类型重复也直接失败（一个类型只能有一个实现）。</p>
 */
@Slf4j
@Component
public class WorkflowNodeRegistry {

    private final Map<String, WorkflowNodeHandler> handlers;

    public WorkflowNodeRegistry(List<WorkflowNodeHandler> handlerBeans) {
        Map<String, WorkflowNodeHandler> byType = new LinkedHashMap<>();
        for (WorkflowNodeHandler handler : handlerBeans) {
            WorkflowNodeHandler previous = byType.putIfAbsent(handler.type(), handler);
            if (previous != null) {
                throw new IllegalStateException("节点类型 " + handler.type() + " 有多个处理器实现: "
                        + previous.getClass().getName() + " / " + handler.getClass().getName());
            }
        }
        this.handlers = Collections.unmodifiableMap(byType);
    }

    /** 取处理器；类型没实现时报 5007（画布里出现引擎不认识的节点类型） */
    public WorkflowNodeHandler get(String type) {
        WorkflowNodeHandler handler = handlers.get(type);
        if (handler == null) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, "节点类型缺少处理器实现: " + type);
        }
        return handler;
    }

    /** 启动校验：P0 的 8 种节点类型必须全部有实现 */
    @PostConstruct
    public void verifyCompleteness() {
        Set<WorkflowNodeTypeEnum> missing = EnumSet.noneOf(WorkflowNodeTypeEnum.class);
        for (WorkflowNodeTypeEnum nodeType : WorkflowNodeTypeEnum.values()) {
            if (!handlers.containsKey(nodeType.type())) {
                missing.add(nodeType);
            }
        }
        if (!missing.isEmpty()) {
            List<String> names = new ArrayList<>();
            missing.forEach(nodeType -> names.add(nodeType.type()));
            throw new IllegalStateException("以下节点类型没有处理器实现: " + String.join(", ", names));
        }
        log.info("工作流节点处理器装配完成: {}", handlers.keySet());
    }
}
