package com.hify.workflow.service;

/**
 * 运行时边定义（从 graph_json 解析而来）。
 *
 * @param id             边 id
 * @param source         源节点 id
 * @param target         目标节点 id
 * @param sourceAnchorId 源节点上的出锚点 id，分支节点靠它区分走哪条分支
 */
public record EdgeDef(String id, String source, String target, String sourceAnchorId) {

    /** 分支出锚点后缀：{@code branch_1-out-2} 的 {@code -out-} */
    private static final String BRANCH_OUT = "-out-";

    /**
     * 取该边对应的分支序号（仅分支节点的出边有意义）。
     *
     * <p>分支节点的出锚点由画布按 case 下标生成，形如 {@code branch_1-out-0}；序号即
     * {@code properties.config.cases} 的下标。非分支节点（锚点形如 {@code llm_1_0}）返回 {@code null}。</p>
     */
    public Integer branchCaseIndex() {
        if (sourceAnchorId == null) {
            return null;
        }
        String prefix = source + BRANCH_OUT;
        if (!sourceAnchorId.startsWith(prefix)) {
            return null;
        }
        try {
            return Integer.valueOf(sourceAnchorId.substring(prefix.length()));
        } catch (NumberFormatException e) {
            // 锚点后缀不是数字（画布异常），按「不属于任何分支」处理
            return null;
        }
    }
}
