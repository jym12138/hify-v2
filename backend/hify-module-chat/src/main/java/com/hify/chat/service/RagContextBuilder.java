package com.hify.chat.service;

import com.hify.common.util.TokenEstimator;
import com.hify.knowledge.service.RetrievalHit;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * RAG 上下文拼装（tech-solutions §3.8）：把检索命中裁进 token 预算，渲染成带编号 {@code [1..n]}
 * 的 system 追加段。
 *
 * <p>两个必须守住的约定：</p>
 * <ul>
 *   <li><b>编号与内容一一对应</b>：编号按「最终进入 prompt 的顺序」分配，被预算砍掉的块不参与编号——
 *       否则模型引用 {@code [3]} 会指向一份根本没进 prompt 的资料，是最隐蔽的幻觉来源；</li>
 *   <li><b>至少保留一块</b>：首块即便单块超预算也保留（绑了知识库却一块都不给，等于静默降级为无 RAG）。</li>
 * </ul>
 *
 * <p>调用方拿 {@link RagContext#kept()} 落引用快照、发 reference 事件，两者必须同源，
 * 这样前端角标、落库快照、prompt 编号三者天然一致。</p>
 */
public class RagContextBuilder {

    /** 引用指令（拼在应用系统提示词之后） */
    private static final String INSTRUCTION =
            "请优先依据下列资料回答问题，并在回答中用 [n] 标注引用来源；资料未覆盖的内容请直接说明，不要编造。";

    /** 资料块的 token 预算（指令 + 全部块正文） */
    private final int tokenBudget;

    public RagContextBuilder(int tokenBudget) {
        this.tokenBudget = tokenBudget;
    }

    /**
     * 按预算裁剪命中并渲染 system 追加段。
     *
     * @param hits 检索命中（须已按相似度降序）
     * @return 上下文；无命中时 {@link RagContext#systemSuffix()} 为 null（调用方不加段）
     */
    public RagContext build(List<RetrievalHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return RagContext.EMPTY;
        }

        List<RetrievalHit> kept = new ArrayList<>(hits.size());
        StringBuilder body = new StringBuilder();
        int remaining = tokenBudget - TokenEstimator.estimate(INSTRUCTION);

        for (RetrievalHit hit : hits) {
            // 编号即最终顺序（kept.size() + 1），先渲染再估算，保证编号与内容一致
            String block = renderBlock(hit, kept.size() + 1);
            int cost = TokenEstimator.estimate(block);
            if (!kept.isEmpty() && cost > remaining) {
                break;   // 连续窗口语义：放不下就停，不跳过它去试更小的块
            }
            kept.add(hit);
            body.append(block);
            remaining -= cost;
        }

        return new RagContext(INSTRUCTION + "\n\n" + body, List.copyOf(kept));
    }

    /** 渲染单个资料块：{@code [n] 《文档名》标题路径\n正文} */
    private String renderBlock(RetrievalHit hit, int index) {
        StringBuilder sb = new StringBuilder();
        sb.append('[').append(index).append("] 《").append(hit.documentName()).append('》');
        if (StringUtils.hasText(hit.titlePath())) {
            sb.append(' ').append(hit.titlePath());
        }
        return sb.append('\n').append(hit.content()).append("\n\n").toString();
    }

    /**
     * 拼装结果。
     *
     * @param systemSuffix system 追加段（含指令与资料块）；无命中为 null
     * @param kept         实际进入 prompt 的命中（顺序即引用编号 1..n）
     */
    public record RagContext(String systemSuffix, List<RetrievalHit> kept) {

        /** 未启用 RAG / 无命中：不加 system 段、无引用 */
        public static final RagContext EMPTY = new RagContext(null, List.of());

        public boolean isEmpty() {
            return kept.isEmpty();
        }
    }
}
