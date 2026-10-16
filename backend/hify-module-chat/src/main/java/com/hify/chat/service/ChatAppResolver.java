package com.hify.chat.service;

import com.hify.chat.enums.ChatErrorCode;
import com.hify.chat.exception.ChatException;
import com.hify.system.dto.response.AppDetailVO;
import com.hify.system.exception.SystemException;
import com.hify.system.service.AppService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 对话链路共用的应用解析：内部对话（/api/v1/chat/stream）与开放接口
 * （/v1/open/chat/completions）对「应用可用」的判定必须一致，故收敛到一处。
 *
 * <p>只做校验与查询，不碰会话——两条链路的差异（会话落库 / 无状态）在各自的 service 里。</p>
 */
@Component
@RequiredArgsConstructor
public class ChatAppResolver {

    private final AppService appService;

    /**
     * 校验应用存在且启用，返回应用详情（含提示词与知识库绑定）。
     *
     * <p><b>只判「应用可用」，不判「配置齐了」</b>：对话型应用要模型、工作流型应用要已发布的工作流，
     * 两者的前置条件不同，各自的闸在各自链路上（{@link #requireChatModel} / {@code WorkflowChatResolver}）。
     * 混在一起会导致「工作流型应用没配模型就完全进不来」。</p>
     *
     * @throws ChatException 应用不存在/已停用（6002）
     */
    public AppDetailVO requireEnabledApp(Long appId) {
        AppDetailVO app;
        try {
            app = appService.detail(appId);
        } catch (SystemException e) {
            throw new ChatException(ChatErrorCode.APP_UNAVAILABLE);
        }
        if (!"ENABLED".equals(app.getStatus())) {
            throw new ChatException(ChatErrorCode.APP_UNAVAILABLE, "应用已停用");
        }
        return app;
    }

    /**
     * 校验对话型应用已绑定对话模型。
     *
     * @throws ChatException 未配置模型（6003）
     */
    public void requireChatModel(AppDetailVO app) {
        if (!StringUtils.hasText(app.getModelId())) {
            throw new ChatException(ChatErrorCode.APP_MODEL_NOT_CONFIGURED);
        }
    }

    /** 应用是否启用 RAG（绑了知识库即视为启用；是否命中由检索决定） */
    public boolean ragEnabled(AppDetailVO app) {
        return app.getKbIds() != null && !app.getKbIds().isEmpty();
    }
}
