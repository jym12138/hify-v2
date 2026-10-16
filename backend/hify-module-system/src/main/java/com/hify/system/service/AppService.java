package com.hify.system.service;

import com.hify.common.result.PageResult;
import com.hify.system.dto.request.AppCreateRequest;
import com.hify.system.dto.request.AppQuery;
import com.hify.system.dto.request.AppStatusCommand;
import com.hify.system.dto.request.AppUpdateRequest;
import com.hify.system.dto.response.AppDetailVO;
import com.hify.system.dto.response.AppVO;

/**
 * 应用管理业务（对话型应用；模型/知识库均为跨模块字符串弱关联）。
 */
public interface AppService {

    /** 分页查询（不含 promptTemplate 大字段） */
    PageResult<AppVO> pageApps(AppQuery query);

    /** 详情（含 promptTemplate，编辑回显用） */
    AppDetailVO detail(Long id);

    /** 创建（校验 appCode 唯一、绑定模型有效且为启用的 CHAT 模型） */
    AppVO create(AppCreateRequest request);

    /** 更新（appCode 不可改；同上校验绑定模型） */
    AppVO update(Long id, AppUpdateRequest request);

    /** 启用/停用 */
    AppVO changeStatus(Long id, AppStatusCommand command);

    /** 删除（逻辑删；API Key 的 app_id 弱关联随之失效） */
    void delete(Long id);
}
