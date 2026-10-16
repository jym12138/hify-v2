package com.hify.system.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.result.PageResult;
import com.hify.system.domain.User;
import com.hify.system.dto.request.UserCreateRequest;
import com.hify.system.dto.request.UserQuery;
import com.hify.system.dto.request.UserUpdateRequest;
import com.hify.system.dto.response.UserVO;
import com.hify.system.enums.SystemErrorCode;
import com.hify.system.enums.UserRoleEnum;
import com.hify.system.enums.UserStatusEnum;
import com.hify.system.exception.SystemException;
import com.hify.system.mapper.UserMapper;
import com.hify.system.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 用户管理业务实现。
 */
@Service
@RequiredArgsConstructor
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {

    private final PasswordEncoder passwordEncoder;

    @Override
    public PageResult<UserVO> pageUsers(UserQuery query) {
        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();

        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(query.getKeyword())) {
            wrapper.and(w -> w.like(User::getUsername, query.getKeyword())
                    .or()
                    .like(User::getNickname, query.getKeyword()));
        }
        if (StringUtils.hasText(query.getRole())) {
            wrapper.eq(User::getRole, query.getRole());
        }
        wrapper.orderByDesc(User::getCreateTime);

        Page<User> result = page(new Page<>(page, pageSize), wrapper);
        List<UserVO> list = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UserVO create(UserCreateRequest request) {
        checkUsernameUnique(request.getUsername());

        User user = new User();
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setNickname(request.getNickname());
        user.setRole(request.getRole());
        user.setEmail(request.getEmail());
        user.setStatus(toStatus(request.getEnabled()));
        save(user);
        return toVO(user);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UserVO update(Long id, UserUpdateRequest request) {
        User user = getExisting(id);
        user.setNickname(request.getNickname());
        user.setRole(request.getRole());
        user.setEmail(request.getEmail());
        user.setStatus(toStatus(request.getEnabled()));
        if (StringUtils.hasText(request.getPassword())) {
            user.setPassword(passwordEncoder.encode(request.getPassword()));
        }
        updateById(user);
        return toVO(user);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        User user = getExisting(id);

        Long currentUserId = currentUserId();
        if (currentUserId != null && currentUserId.equals(id)) {
            throw new SystemException(SystemErrorCode.CANNOT_DELETE_SELF);
        }
        if (UserRoleEnum.ADMIN.name().equals(user.getRole())) {
            long adminCount = count(new LambdaQueryWrapper<User>().eq(User::getRole, UserRoleEnum.ADMIN.name()));
            if (adminCount <= 1) {
                throw new SystemException(SystemErrorCode.CANNOT_DELETE_LAST_ADMIN);
            }
        }
        removeById(id);
    }

    /** 登录名唯一校验（登录名不可改，故无需排除 id） */
    private void checkUsernameUnique(String username) {
        long exists = count(new LambdaQueryWrapper<User>().eq(User::getUsername, username));
        if (exists > 0) {
            throw new SystemException(SystemErrorCode.USERNAME_EXISTS, "用户名已存在: " + username);
        }
    }

    /** 查用户，不存在抛业务异常 */
    private User getExisting(Long id) {
        User user = getById(id);
        if (user == null) {
            throw new SystemException(SystemErrorCode.USER_NOT_FOUND, "用户不存在: id=" + id);
        }
        return user;
    }

    /** 布尔 enabled → 状态枚举 name（默认启用） */
    private String toStatus(Boolean enabled) {
        return Boolean.FALSE.equals(enabled) ? UserStatusEnum.DISABLED.name() : UserStatusEnum.ENABLED.name();
    }

    /** 当前登录用户 id；无登录态（异步/系统内部）返回 null */
    private Long currentUserId() {
        try {
            return StpUtil.isLogin() ? StpUtil.getLoginIdAsLong() : null;
        } catch (Exception e) {
            return null;
        }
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
