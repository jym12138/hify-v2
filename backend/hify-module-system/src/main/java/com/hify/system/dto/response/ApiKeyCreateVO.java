package com.hify.system.dto.response;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 创建 API Key 出参：在 {@link ApiKeyVO} 基础上额外携带一次明文。
 *
 * <p>apiKey 明文仅在创建响应中出现这一次，此后任何接口（含本接口再查）都只回掩码；
 * 前端必须引导用户立即复制保存，丢失只能重建。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ApiKeyCreateVO extends ApiKeyVO {

    /** 完整明文 Key（hify_ 前缀，仅此一次回显） */
    private String apiKey;
}
