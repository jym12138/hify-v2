package com.hify.workflow.service;

import com.hify.workflow.enums.WorkflowNodeTypeEnum;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 运行时工作流图（由 {@link WorkflowGraphParser} 解析 graph_json 得到，已校验且无环）。
 *
 * <p>只读视图：节点按画布顺序保留，出/入边表在构造时一次建好，调度期不再变动。</p>
 */
public class WorkflowGraph {

    private final Map<String, NodeDef> nodes;
    private final List<EdgeDef> edges;
    private final Map<String, List<EdgeDef>> outEdges;
    private final Map<String, List<EdgeDef>> inEdges;
    private final String startNodeId;
    private final List<String> endNodeIds;

    WorkflowGraph(Map<String, NodeDef> nodes, List<EdgeDef> edges) {
        this.nodes = Collections.unmodifiableMap(new LinkedHashMap<>(nodes));
        this.edges = List.copyOf(edges);

        Map<String, List<EdgeDef>> out = new LinkedHashMap<>();
        Map<String, List<EdgeDef>> in = new LinkedHashMap<>();
        for (String nodeId : nodes.keySet()) {
            out.put(nodeId, new ArrayList<>());
            in.put(nodeId, new ArrayList<>());
        }
        for (EdgeDef edge : edges) {
            out.get(edge.source()).add(edge);
            in.get(edge.target()).add(edge);
        }
        this.outEdges = freeze(out);
        this.inEdges = freeze(in);

        this.startNodeId = nodes.values().stream()
                .filter(node -> WorkflowNodeTypeEnum.START.type().equals(node.type()))
                .map(NodeDef::id)
                .findFirst()
                .orElse(null);
        this.endNodeIds = nodes.values().stream()
                .filter(node -> WorkflowNodeTypeEnum.END.type().equals(node.type()))
                .map(NodeDef::id)
                .toList();
    }

    private static Map<String, List<EdgeDef>> freeze(Map<String, List<EdgeDef>> source) {
        Map<String, List<EdgeDef>> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(key, List.copyOf(value)));
        return Collections.unmodifiableMap(result);
    }

    public Map<String, NodeDef> nodes() {
        return nodes;
    }

    public NodeDef node(String nodeId) {
        return nodes.get(nodeId);
    }

    public List<EdgeDef> edges() {
        return edges;
    }

    /** 某节点的全部出边（无则空列表） */
    public List<EdgeDef> outEdges(String nodeId) {
        return outEdges.getOrDefault(nodeId, List.of());
    }

    /** 某节点的全部入边（无则空列表） */
    public List<EdgeDef> inEdges(String nodeId) {
        return inEdges.getOrDefault(nodeId, List.of());
    }

    /** 某节点的静态入度（= 入边条数） */
    public int indegree(String nodeId) {
        return inEdges(nodeId).size();
    }

    /** 开始节点 id（已校验非空） */
    public String startNodeId() {
        return startNodeId;
    }

    /** 全部结束节点 id（已校验至少一个） */
    public List<String> endNodeIds() {
        return endNodeIds;
    }
}
