package com.hify.workflow.service;

import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.exception.WorkflowException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * {@link WorkflowGraphParser}：LogicFlow 原生画布形状的解析、结构校验与环检测。
 *
 * <p>构造的 JSON 刻意用画布真实形状（节点配置在 {@code properties.config}、
 * 边用 {@code sourceNodeId / targetNodeId / sourceAnchorId}），而不是文档里那套旧字段名。</p>
 */
class WorkflowGraphParserTest {

    private final WorkflowGraphParser parser = new WorkflowGraphParser();

    // ---------------- 正常图 ----------------

    @Test
    @DisplayName("线性图 start→llm→end：解析出起止节点与出入边表")
    void parsesLinearGraph() {
        WorkflowGraph graph = parser.parse(graph(
                List.of(node("start_1", "start"), node("llm_1", "llm"), node("end_1", "end")),
                List.of(edge("e1", "start_1", "llm_1"), edge("e2", "llm_1", "end_1"))));

        assertThat(graph.nodes()).hasSize(3);
        assertThat(graph.startNodeId()).isEqualTo("start_1");
        assertThat(graph.endNodeIds()).containsExactly("end_1");
        assertThat(graph.outEdges("llm_1")).extracting(EdgeDef::target).containsExactly("end_1");
        assertThat(graph.inEdges("llm_1")).extracting(EdgeDef::source).containsExactly("start_1");
        assertThat(graph.indegree("start_1")).isZero();
        assertThat(graph.indegree("end_1")).isEqualTo(1);
    }

    @Test
    @DisplayName("分支汇合图：两条腿汇到同一个 end，分支序号由锚点后缀给出")
    void parsesBranchJoinGraph() {
        WorkflowGraph graph = parser.parse(graph(
                List.of(node("start_1", "start"), node("branch_1", "branch"),
                        node("llm_1", "llm"), node("llm_2", "llm"), node("end_1", "end")),
                List.of(
                        edge("e1", "start_1", "branch_1"),
                        edge("e2", "branch_1", "llm_1", "branch_1-out-0"),
                        edge("e3", "branch_1", "llm_2", "branch_1-out-1"),
                        edge("e4", "llm_1", "end_1"),
                        edge("e5", "llm_2", "end_1"))));

        assertThat(graph.indegree("end_1")).isEqualTo(2);
        assertThat(graph.outEdges("branch_1"))
                .extracting(EdgeDef::branchCaseIndex)
                .containsExactly(0, 1);
        // 普通节点的锚点形如 llm_1_0，不属于任何分支
        assertThat(graph.outEdges("llm_1").get(0).branchCaseIndex()).isNull();
    }

    @Test
    @DisplayName("节点 text 兼容字符串与 LogicFlow 的 {x,y,value} 两种形态")
    void parsesBothTextShapes() {
        Map<String, Object> plain = node("start_1", "start");
        plain.put("text", "开始");

        Map<String, Object> wrapped = node("llm_1", "llm");
        wrapped.put("text", Map.of("x", 100, "y", 200, "value", "大模型"));

        WorkflowGraph graph = parser.parse(graph(
                List.of(plain, wrapped, node("end_1", "end")),
                List.of(edge("e1", "start_1", "llm_1"), edge("e2", "llm_1", "end_1"))));

        assertThat(graph.node("start_1").text()).isEqualTo("开始");
        assertThat(graph.node("llm_1").text()).isEqualTo("大模型");
    }

    @Test
    @DisplayName("节点配置取自 properties.config，而非顶层 config")
    void readsConfigFromProperties() {
        Map<String, Object> llm = node("llm_1", "llm");
        llm.put("config", Map.of("model", "顶层应被忽略"));

        WorkflowGraph graph = parser.parse(graph(
                List.of(node("start_1", "start"), llm, node("end_1", "end")),
                List.of(edge("e1", "start_1", "llm_1"), edge("e2", "llm_1", "end_1"))));

        assertThat(graph.node("llm_1").config()).containsEntry("model", "deepseek-chat");
    }

    @Test
    @DisplayName("边 id 缺失或重复时合成稳定 id，不影响调度")
    void synthesizesEdgeId() {
        WorkflowGraph graph = parser.parse(graph(
                List.of(node("start_1", "start"), node("end_1", "end")),
                List.of(edge(null, "start_1", "end_1"))));

        assertThat(graph.edges()).hasSize(1);
        assertThat(graph.edges().get(0).id()).isEqualTo("start_1->end_1#0");
    }

    // ---------------- 环检测 ----------------

    @Test
    @DisplayName("含环图报 5008，且报错信息带具体环路径")
    void rejectsCyclicGraph() {
        WorkflowException exception = assertError(WorkflowErrorCode.GRAPH_HAS_CYCLE, () -> parser.parse(graph(
                List.of(node("start_1", "start"), node("llm_1", "llm"),
                        node("branch_1", "branch"), node("end_1", "end")),
                List.of(
                        edge("e1", "start_1", "llm_1"),
                        edge("e2", "llm_1", "branch_1"),
                        edge("e3", "branch_1", "llm_1"),
                        edge("e4", "branch_1", "end_1")))));

        assertThat(exception.getMessage()).contains("循环").contains("llm_1").contains("branch_1");
    }

    @Test
    @DisplayName("自环连线按 5007 拦下（在环检测之前）")
    void rejectsSelfLoop() {
        assertError(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, () -> parser.parse(graph(
                List.of(node("start_1", "start"), node("llm_1", "llm"), node("end_1", "end")),
                List.of(edge("e1", "start_1", "llm_1"), edge("e2", "llm_1", "llm_1"),
                        edge("e3", "llm_1", "end_1")))));
    }

    // ---------------- 结构校验 ----------------

    @Test
    @DisplayName("空图 / 缺开始 / 多开始 / 缺结束 都报 5007")
    void rejectsInvalidStructure() {
        assertError(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, () -> parser.parse(graph(List.of(), List.of())));

        assertError(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, () -> parser.parse(graph(
                List.of(node("llm_1", "llm"), node("end_1", "end")), List.of())));

        assertError(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, () -> parser.parse(graph(
                List.of(node("start_1", "start"), node("start_2", "start"), node("end_1", "end")),
                List.of())));

        assertError(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, () -> parser.parse(graph(
                List.of(node("start_1", "start"), node("llm_1", "llm")),
                List.of(edge("e1", "start_1", "llm_1")))));
    }

    @Test
    @DisplayName("不支持的节点类型报 5007")
    void rejectsUnsupportedNodeType() {
        assertError(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, () -> parser.parse(graph(
                List.of(node("start_1", "start"), node("loop_1", "loop"), node("end_1", "end")),
                List.of(edge("e1", "start_1", "loop_1"), edge("e2", "loop_1", "end_1")))));
    }

    @Test
    @DisplayName("边两端节点不存在、节点 id 重复 都报 5007")
    void rejectsDanglingEdgeAndDuplicateId() {
        assertError(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, () -> parser.parse(graph(
                List.of(node("start_1", "start"), node("end_1", "end")),
                List.of(edge("e1", "start_1", "ghost_1"), edge("e2", "start_1", "end_1")))));

        assertError(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, () -> parser.parse(graph(
                List.of(node("start_1", "start"), node("start_1", "start"), node("end_1", "end")),
                List.of(edge("e1", "start_1", "end_1")))));
    }

    @Test
    @DisplayName("非开始节点缺上游连线报 5007（否则该节点永远不会被执行）")
    void rejectsOrphanNode() {
        assertError(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, () -> parser.parse(graph(
                List.of(node("start_1", "start"), node("llm_1", "llm"),
                        node("llm_2", "llm"), node("end_1", "end")),
                List.of(edge("e1", "start_1", "llm_1"), edge("e2", "llm_1", "end_1"),
                        edge("e3", "llm_2", "end_1")))));
    }

    @Test
    @DisplayName("graph_json 不是对象或缺 nodes/edges 数组报 5002")
    void rejectsMalformedGraphJson() {
        assertError(WorkflowErrorCode.GRAPH_INVALID, () -> parser.parse(null));
        assertError(WorkflowErrorCode.GRAPH_INVALID, () -> parser.parse("not-a-map"));
        assertError(WorkflowErrorCode.GRAPH_INVALID, () -> parser.parse(Map.of("nodes", List.of())));
        assertError(WorkflowErrorCode.GRAPH_INVALID, () -> parser.parse(
                Map.of("nodes", "not-a-list", "edges", List.of())));
    }

    // ---------------- 构造画布 JSON ----------------

    /** 造一个节点：配置放在 properties.config 里（画布真实形状） */
    private static Map<String, Object> node(String id, String type) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", id);
        node.put("type", type);
        Map<String, Object> config = new LinkedHashMap<>();
        if ("llm".equals(type)) {
            config.put("model", "deepseek-chat");
        }
        node.put("properties", Map.of("config", config));
        return node;
    }

    private static Map<String, Object> edge(String id, String source, String target) {
        return edge(id, source, target, source + "_0");
    }

    private static Map<String, Object> edge(String id, String source, String target, String sourceAnchorId) {
        Map<String, Object> edge = new LinkedHashMap<>();
        if (id != null) {
            edge.put("id", id);
        }
        edge.put("sourceNodeId", source);
        edge.put("targetNodeId", target);
        edge.put("sourceAnchorId", sourceAnchorId);
        return edge;
    }

    private static Map<String, Object> graph(List<Object> nodes, List<Object> edges) {
        Map<String, Object> graph = new LinkedHashMap<>();
        graph.put("nodes", new ArrayList<>(nodes));
        graph.put("edges", new ArrayList<>(edges));
        return graph;
    }

    private static WorkflowException assertError(WorkflowErrorCode expected, ThrowingCallable callable) {
        WorkflowException exception = catchThrowableOfType(callable, WorkflowException.class);
        assertThat(exception).as("期望抛出 WorkflowException(%s)", expected.name()).isNotNull();
        assertThat(exception.getErrorCode()).isEqualTo(expected.getCode());
        return exception;
    }
}
