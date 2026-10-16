package com.hify.system.controller;

import com.hify.common.result.Result;
import com.hify.framework.log.Log;
import com.hify.framework.log.LogType;
import com.hify.system.dto.request.ChangePasswordRequest;
import com.hify.system.dto.request.LoginRequest;
import com.hify.system.dto.response.LoginVO;
import com.hify.system.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录认证接口：/api/v1/auth。login 已在 WebMvcConfig 白名单放行。
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    @Log(value = "auth.login", type = LogType.LOGIN)
    public Result<LoginVO> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok(authService.login(request));
    }

    @PostMapping("/logout")
    @Log("auth.logout")
    public Result<Void> logout() {
        authService.logout();
        return Result.ok();
    }

    @PostMapping("/change-password")
    @Log("auth.changePassword")
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(request);
        return Result.ok();
    }
}
