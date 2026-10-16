package com.hify.system.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.system.domain.User;
import com.hify.system.dto.request.ChangePasswordRequest;
import com.hify.system.dto.request.LoginRequest;
import com.hify.system.dto.response.LoginVO;
import com.hify.system.dto.response.UserVO;
import com.hify.system.enums.SystemErrorCode;
import com.hify.system.enums.UserStatusEnum;
import com.hify.system.exception.SystemException;
import com.hify.system.mapper.UserMapper;
import com.hify.system.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 登录认证业务实现。
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl extends ServiceImpl<UserMapper, User> implements AuthService {

    private final PasswordEncoder passwordEncoder;

    @Override
    public LoginVO login(LoginRequest request) {
        User user = getOne(new LambdaQueryWrapper<User>().eq(User::getUsername, request.getUsername()), false);
        // 统一提示「用户名或密码错误」，避免泄露账号是否存在
        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new SystemException(SystemErrorCode.LOGIN_FAILED);
        }
        if (UserStatusEnum.DISABLED.name().equals(user.getStatus())) {
            throw new SystemException(SystemErrorCode.USER_DISABLED);
        }

        StpUtil.login(user.getId());
        // 用户名写入 Token-Session：审计切面（audit 模块）据此回显操作人，
        // 不依赖 system → audit 的模块依赖（audit 只读 sa-token 会话）
        StpUtil.getSession().set("username", user.getUsername());

        LoginVO vo = new LoginVO();
        vo.setToken(StpUtil.getTokenValue());
        vo.setUser(toVO(user));
        return vo;
    }

    @Override
    public void logout() {
        StpUtil.logout();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changePassword(ChangePasswordRequest request) {
        long userId = StpUtil.getLoginIdAsLong();
        User user = getById(userId);
        if (user == null) {
            throw new SystemException(SystemErrorCode.USER_NOT_FOUND, "用户不存在: id=" + userId);
        }
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPassword())) {
            throw new SystemException(SystemErrorCode.OLD_PASSWORD_WRONG);
        }
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        updateById(user);
        // 密码已变更，按 loginId 踢掉该用户所有会话（含当前设备），强制重新登录
        StpUtil.logout(userId);
    }

    /** 实体转 VO（私有，不散落到别处） */
    private UserVO toVO(User user) {
        UserVO vo = new UserVO();
        vo.setId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setNickname(user.getNickname());
        vo.setRole(user.getRole());
        vo.setEmail(user.getEmail());
        vo.setEnabled(UserStatusEnum.ENABLED.name().equals(user.getStatus()));
        vo.setCreatedAt(user.getCreateTime());
        return vo;
    }
}
