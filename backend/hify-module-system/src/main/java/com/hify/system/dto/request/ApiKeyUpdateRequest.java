package com.hify.system.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 更新 API Key 入参（仅可改元信息，密钥本身不可换；换 Key = 新建 + 删除旧 Key）。
 */
@Data
public class ApiKeyUpdateRequest {

    /** 备注名 */
    @NotBlank(message = "名称不能为空")
    @Size(max = 64, message = "名称最长 64 字符")
    private String name;

    /** 归属应用 id（决定开放对话接口用哪个应用的模型/提示词/知识库），可空 = 解除绑定 */
    private Long appId;

    /** 过期时间（可空 = 清除过期，永不过期） */
    private LocalDateTime expiresAt;
}
