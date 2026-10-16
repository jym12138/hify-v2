package com.hify.system.dto.request;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 创建 API Key 入参。
 */
@Data
public class ApiKeyCreateRequest {

    /** 备注名（如「IM机器人用」） */
    @NotBlank(message = "名称不能为空")
    @Size(max = 64, message = "名称最长 64 字符")
    private String name;

    /** 归属应用 id（决定开放对话接口用哪个应用的模型/提示词/知识库），可空 = 不绑定 */
    private Long appId;

    /** 过期时间（可空 = 永不过期；传值必须晚于当前时间） */
    @Future(message = "过期时间必须晚于当前时间")
    private LocalDateTime expiresAt;
}
