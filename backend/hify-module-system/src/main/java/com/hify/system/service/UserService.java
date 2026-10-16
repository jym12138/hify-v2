package com.hify.system.service;

import com.hify.common.result.PageResult;
import com.hify.system.dto.request.UserCreateRequest;
import com.hify.system.dto.request.UserQuery;
import com.hify.system.dto.request.UserUpdateRequest;
import com.hify.system.dto.response.UserVO;

/**
 * 用户管理业务能力（模块对外唯一入口）。
 */
public interface UserService {

    /** 分页查询用户 */
    PageResult<UserVO> pageUsers(UserQuery query);

    /** 创建用户，返回用户信息 */
    UserVO create(UserCreateRequest request);

    /** 更新用户（登录名不可改），返回用户信息 */
    UserVO update(Long id, UserUpdateRequest request);

    /** 删除用户（逻辑删除） */
    void delete(Long id);
}
