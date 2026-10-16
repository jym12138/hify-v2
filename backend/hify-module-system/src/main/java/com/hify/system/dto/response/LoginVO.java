package com.hify.system.dto.response;

import lombok.Data;

/**
 * 登录出参。
 */
@Data
public class LoginVO {

    /** sa-token 凭证（前端存入 localStorage，后续请求放 header: satoken） */
    private String token;

    /** 用户信息 */
    private UserVO user;
}
