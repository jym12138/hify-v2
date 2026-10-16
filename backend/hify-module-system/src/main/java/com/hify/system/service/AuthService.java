package com.hify.system.service;

import com.hify.system.dto.request.ChangePasswordRequest;
import com.hify.system.dto.request.LoginRequest;
import com.hify.system.dto.response.LoginVO;

/**
 * 登录认证业务能力。
 */
public interface AuthService {

    /** 登录，返回 sa-token 凭证 + 用户信息 */
    LoginVO login(LoginRequest request);

    /** 退出登录 */
    void logout();

    /** 修改当前登录用户密码 */
    void changePassword(ChangePasswordRequest request);
}
