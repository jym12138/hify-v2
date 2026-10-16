package com.hify.workflow.service;

import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowNodeTypeEnum;
import com.hify.workflow.exception.WorkflowException;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * graph_json → {@link WorkflowGraph}：解析、结构校验、环检测。
 *
 * <p>画布数据是 LogicFlow 原生形状，节点自定义配置在 {@code properties.config}（不是顶层 config），
 * 边用 {@code sourceNodeId / targetNodeId / sourceAnchorId}。本类是整个引擎里唯一直接接触
 * graph_json 原始结构的地方。</p>
 *
 * <p><b>环检测</b>：MVP 只支持无环图（循环留待 P1 的迭代容器节点）。用 Kahn 消解，消不掉的
 * 节点即在环上，报错信息里带上一条具体环路径，方便用户回画布定位。</p>
 */
@Component
public class WorkflowGraphParser {

    private static final String CONFIG_KEY = "config";
    private static final String PROPERTIES_KEY = "properties";

    /**
     * 解析并校验画布 JSON。
     *
     * @throws WorkflowException 5002 结构非法（不是对象 / 缺 nodes 或 edges 数组）；
     *                           5007 不满足运行条件（空图、缺开始/结束节点、节点类型不支持、边悬空、自环、id 重复）；
     *                           5008 存在环
     */
    public WorkflowGraph parse(Object graphJson) {
        Map<String, Object> root = asMap(graphJson, WorkflowErrorCode.GRAPH_INVALID,
                "工作流图结构非法：需包含 nodes 与 edges 数组");
        List<Object> rawNodes = asList(root.get("nodes"), WorkflowErrorCode.GRAPH_INVALID,
                "工作流图结构非法：nodes 必须是数组");
        List<Object> rawEdges = asList(root.get("edges"), WorkflowErrorCode.GRAPH_INVALID,
                "工作流图结构非法：edges 必须是数组");

        Map<String, NodeDef> nodes = parseNodes(rawNodes);
        List<EdgeDef> edges = parseEdges(rawEdges, nodes);

        validateStructure(nodes, edges);
        checkAcyclic(nodes, edges);

        return new WorkflowGraph(nodes, edges);
    }

    // ---------------- 解析 ----------------

    private Map<String, NodeDef> parseNodes(List<Object> rawNodes) {
        Map<String, NodeDef> nodes = new LinkedHashMap<>();
        for (Object raw : rawNodes) {
            Map<String, Object> map = asMap(raw, WorkflowErrorCode.GRAPH_INVALID, "工作流图结构非法：节点必须是对象");
            String id = asText(map.get("id"));
            if (id == null) {
                throw notRunnable("节点缺少 id");
            }
            String type = asText(map.get("type"));
            if (WorkflowNodeTypeEnum.of(type) == null) {
                throw notRunnable("不支持的节点类型: " + type + "（节点 " + id + "）");
            }
            if (nodes.putIfAbsent(id, new NodeDef(id, type, extractConfig(map), extractText(map))) != null) {
                throw notRunnable("节点 id 重复: " + id);
            }
        }
        return nodes;
    }

    private List<EdgeDef> parseEdges(List<Object> rawEdges, Map<String, NodeDef> nodes) {
        List<EdgeDef> edges = new ArrayList<>();
        Set<String> edgeIds = new HashSet<>();
        for (Object raw : rawEdges) {
            Map<String, Object> map = asMap(raw, WorkflowErrorCode.GRAPH_INVALID, "工作流图结构非法：连线必须是对象");
            String source = asText(map.get("sourceNodeId"));
            String target = asText(map.get("targetNodeId"));
            if (source == null || target == null) {
                throw notRunnable("连线缺少 sourceNodeId / targetNodeId");
            }
            if (!nodes.containsKey(source) || !nodes.containsKey(target)) {
                throw notRunnable("连线两端节点不存在: " + source + " → " + target);
            }
            if (source.equals(target)) {
                throw notRunnable("连线不能指向自身: " + source);
            }
            String edgeId = asText(map.get("id"));
            if (edgeId == null || !edgeIds.add(edgeId)) {
                // 边 id 缺失或重复不影响调度（调度只看节点），补一个稳定的合成 id 即可
                edgeId = source + "->" + target + "#" + edges.size();
            }
            edges.add(new EdgeDef(edgeId, source, target, asText(map.get("sourceAnchorId"))));
        }
        return edges;
    }

    /** 节点自定义配置：取自 {@code properties.config}（LogicFlow 约定） */
    @SuppressWarnings("unchecked")
    private Map<String, Object> extractConfig(Map<String, Object> nodeMap) {
        Object properties = nodeMap.get(PROPERTIES_KEY);
        if (!(properties instanceof Map<?, ?> propertiesMap)) {
            return Map.of();
        }
        Object config = ((Map<String, Object>) propertiesMap).get(CONFIG_KEY);
        if (!(config instanceof Map<?, ?> configMap)) {
            return Map.of();
        }
        return new LinkedHashMap<>((Map<String, Object>) configMap);
    }

    /**
     * 节点文字。LogicFlow 的 getGraphData() 会把非空文字存成 {@code {x, y, value}} 对象，
     * 而新建节点时写进去的是字符串，两种都要能接。
     */
    private String extractText(Map<String, Object> nodeMap) {
        Object text = nodeMap.get("text");
        if (text instanceof String string) {
            return string;
        }
        if (text instanceof Map<?, ?> textMap) {
            return asText(textMap.get("value"));
        }
        return null;
    }

    // ---------------- 校验 ----------------

    private void validateStructure(Map<String, NodeDef> nodes, List<EdgeDef> edges) {
        if (nodes.isEmpty()) {
            throw notRunnable("工作流为空，请先在画布上添加节点");
        }
        long startCount = nodes.values().stream()
                .filter(node -> WorkflowNodeTypeEnum.START.type().equals(node.type()))
                .count();
        if (startCount == 0) {
            throw notRunnable("缺少开始节点");
        }
        if (startCount > 1) {
            throw notRunnable("开始节点只能有一个，当前有 " + startCount + " 个");
        }
        if (nodes.values().stream().noneMatch(node -> WorkflowNodeTypeEnum.END.type().equals(node.type()))) {
            throw notRunnable("缺少结束节点");
        }
        // 入度为 0 的只能是开始节点，否则该节点永远不会被执行
        for (NodeDef node : nodes.values()) {
            boolean hasIncoming = edges.stream().anyMatch(edge -> edge.target().equals(node.id()));
            if (!hasIncoming && !WorkflowNodeTypeEnum.START.type().equals(node.type())) {
                throw notRunnable("节点 " + node.id() + " 没有上游连线，无法被执行");
            }
        }
    }

    /** Kahn 消解；消不掉即存在环 */
    private void checkAcyclic(Map<String, NodeDef> nodes, List<EdgeDef> edges) {
        Map<String, Integer> indegree = new HashMap<>();
        Map<String, List<String>> adjacency = new HashMap<>();
        nodes.keySet().forEach(id -> {
            indegree.put(id, 0);
            adjacency.put(id, new ArrayList<>());
        });
        for (EdgeDef edge : edges) {
            adjacency.get(edge.source()).add(edge.target());
            indegree.merge(edge.target(), 1, Integer::sum);
        }

        Deque<String> ready = new ArrayDeque<>();
        indegree.forEach((id, degree) -> {
            if (degree == 0) {
                ready.add(id);
            }
        });

        int resolved = 0;
        while (!ready.isEmpty()) {
            String id = ready.poll();
            resolved++;
            for (String next : adjacency.get(id)) {
                if (indegree.merge(next, -1, Integer::sum) == 0) {
                    ready.add(next);
                }
            }
        }

        if (resolved < nodes.size()) {
            Set<String> remaining = new HashSet<>();
            indegree.forEach((id, degree) -> {
                if (degree > 0) {
                    remaining.add(id);
                }
            });
            throw new WorkflowException(WorkflowErrorCode.GRAPH_HAS_CYCLE,
                    "工作流图存在循环，请去掉回指的连线：" + findCyclePath(remaining, adjacency));
        }
    }

    /** 在剩余子图里 DFS 找一条具体环路径，形如 {@code llm_1 → branch_1 → llm_1} */
    private String findCyclePath(Set<String> remaining, Map<String, List<String>> adjacency) {
        Map<String, Integer> state = new HashMap<>();
        Deque<String> path = new ArrayDeque<>();
        for (String start : remaining) {
            String cycle = dfs(start, remaining, adjacency, state, path);
            if (cycle != null) {
                return cycle;
            }
        }
        // 理论上不会走到（Kahn 已判定有环），兜底列出涉及节点
        return String.join(" → ", remaining);
    }

    private String dfs(String id, Set<String> remaining, Map<String, List<String>> adjacency,
                       Map<String, Integer> state, Deque<String> path) {
        state.put(id, 1);
        path.addLast(id);
        for (String next : adjacency.get(id)) {
            if (!remaining.contains(next)) {
                continue;
            }
            int nextState = state.getOrDefault(next, 0);
            if (nextState == 1) {
                return renderCycle(path, next);
            }
            if (nextState == 0) {
                String found = dfs(next, remaining, adjacency, state, path);
                if (found != null) {
                    return found;
                }
            }
        }
        path.removeLast();
        state.put(id, 2);
        return null;
    }

    /** 从路径里截出自 {@code from} 起的一段，并回到 {@code from} 收尾 */
    private String renderCycle(Deque<String> path, String from) {
        List<String> cycle = new ArrayList<>();
        boolean started = false;
        for (String id : path) {
            if (id.equals(from)) {
                started = true;
            }
            if (started) {
                cycle.add(id);
            }
        }
        cycle.add(from);
        return String.join(" → ", cycle);
    }

    // ---------------- 取值辅助 ----------------

    private Map<String, Object> asMap(Object value, WorkflowErrorCode errorCode, String message) {
        if (value instanceof Map<?, ?> map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> result = (Map<String, Object>) map;
            return result;
        }
        throw new WorkflowException(errorCode, message);
    }

    private List<Object> asList(Object value, WorkflowErrorCode errorCode, String message) {
        if (value instanceof List<?> list) {
            @SuppressWarnings("unchecked")
            List<Object> result = (List<Object>) list;
            return result;
        }
        throw new WorkflowException(errorCode, message);
    }

    private String asText(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private WorkflowException notRunnable(String message) {
        return new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, message);
    }
}
