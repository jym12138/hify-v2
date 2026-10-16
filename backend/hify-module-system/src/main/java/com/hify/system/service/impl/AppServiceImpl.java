package com.hify.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.result.PageResult;
import com.hify.llm.dto.response.ModelVO;
import com.hify.llm.service.ModelService;
import com.hify.system.domain.App;
import com.hify.system.dto.request.AppCreateRequest;
import com.hify.system.dto.request.AppQuery;
import com.hify.system.dto.request.AppStatusCommand;
import com.hify.system.dto.request.AppUpdateRequest;
import com.hify.system.dto.response.AppDetailVO;
import com.hify.system.dto.response.AppVO;
import com.hify.system.enums.AppStatusEnum;
import com.hify.system.enums.AppTypeEnum;
import com.hify.system.enums.SystemErrorCode;
import com.hify.system.exception.SystemException;
import com.hify.system.mapper.AppMapper;
import com.hify.system.service.AppService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;

/**
 * 应用管理业务实现。
 *
 * <p>跨模块约定（CLAUDE.md）：model_id 只存字符串不联表，绑定校验走
 * {@code system → llm} 单向调用 ModelService；kb_ids 存 jsonb 弱关联，
 * 知识库模块落地前不校验存在性。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppServiceImpl extends ServiceImpl<AppMapper, App> implements AppService {

    private final ModelService modelService;

    @Override
    public PageResult<AppVO> pageApps(AppQuery query) {
        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();

        LambdaQueryWrapper<App> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(query.getKeyword())) {
            wrapper.and(w -> w.like(App::getName, query.getKeyword())
                    .or()
                    .like(App::getAppCode, query.getKeyword()));
        }
        if (StringUtils.hasText(query.getStatus())) {
            wrapper.eq(App::getStatus, query.getStatus());
        }
        wrapper.orderByDesc(App::getCreateTime);

        Page<App> result = page(new Page<>(page, pageSize), wrapper);
        List<AppVO> list = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public AppDetailVO detail(Long id) {
        App app = getExisting(id);
        AppDetailVO vo = new AppDetailVO();
        copyToVO(app, vo);
        vo.setPromptTemplate(app.getPromptTemplate());
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AppVO create(AppCreateRequest request) {
        checkAppCodeUnique(request.getAppCode(), null);
        String appType = parseAppType(request.getAppType());
        checkModel(request.getModelId());

        App app = new App();
        app.setAppCode(request.getAppCode());
        app.setName(request.getName());
        app.setDescription(request.getDescription());
        app.setAppType(appType);
        app.setModelId(request.getModelId());
        app.setPromptTemplate(request.getPromptTemplate());
        app.setKbIds(request.getKbIds());
        // 工作流绑定只在工作流型应用上有意义：对话型应用即使传了也丢弃，避免留下「看起来绑了但不生效」的脏字段
        app.setWfDefinitionId(AppTypeEnum.WORKFLOW.name().equals(appType) ? request.getWfDefinitionId() : null);
        app.setStatus(AppStatusEnum.ENABLED.name());
        save(app);

        log.info("创建应用: id={}, appCode={}, name={}, appType={}, modelId={}, wfDefinitionId={}",
                app.getId(), app.getAppCode(), app.getName(), app.getAppType(), app.getModelId(),
                app.getWfDefinitionId());
        return toVO(app);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AppVO update(Long id, AppUpdateRequest request) {
        App app = getExisting(id);
        checkModel(request.getModelId());

        app.setName(request.getName());
        app.setDescription(request.getDescription());
        app.setModelId(request.getModelId());
        app.setPromptTemplate(request.getPromptTemplate());
        app.setKbIds(request.getKbIds());
        app.setWfDefinitionId(request.getWfDefinitionId());
        updateById(app);

        log.info("更新应用: id={}, name={}, modelId={}, wfDefinitionId={}",
                app.getId(), app.getName(), app.getModelId(), app.getWfDefinitionId());
        return toVO(app);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AppVO changeStatus(Long id, AppStatusCommand command) {
        App app = getExisting(id);
        String target = command.getStatus();
        if (!target.equals(app.getStatus())) {
            app.setStatus(target);
            updateById(app);
            log.info("变更应用状态: id={}, appCode={}, status={}", app.getId(), app.getAppCode(), target);
        }
        return toVO(app);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        App app = getExisting(id);
        removeById(id);
        log.info("删除应用: id={}, appCode={}, name={}", app.getId(), app.getAppCode(), app.getName());
    }

    /** 查应用，不存在抛业务异常 */
    private App getExisting(Long id) {
        App app = getById(id);
        if (app == null) {
            throw new SystemException(SystemErrorCode.APP_NOT_FOUND, "应用不存在: id=" + id);
        }
        return app;
    }

    /** 校验 appCode 全局唯一（不含自身；逻辑删记录由 deleted 字段隔离） */
    private void checkAppCodeUnique(String appCode, Long excludeId) {
        Long count = getBaseMapper().selectCount(new LambdaQueryWrapper<App>()
                .eq(App::getAppCode, appCode)
                .ne(excludeId != null, App::getId, excludeId));
        if (count != null && count > 0) {
            throw new SystemException(SystemErrorCode.APP_CODE_EXISTS, "应用编码已存在: " + appCode);
        }
    }

    /** 解析应用类型：可空缺省 CHAT；非法值直接报错，不静默落到 CHAT（否则前端传错类型会建出意料之外的应用） */
    private String parseAppType(String appType) {
        if (!StringUtils.hasText(appType)) {
            return AppTypeEnum.CHAT.name();
        }
        String normalized = appType.trim().toUpperCase(Locale.ROOT);
        for (AppTypeEnum value : AppTypeEnum.values()) {
            if (value.name().equals(normalized)) {
                return normalized;
            }
        }
        throw new SystemException(SystemErrorCode.APP_TYPE_INVALID,
                "应用类型非法: " + appType + "（仅支持 CHAT / WORKFLOW）");
    }

    /**
     * 校验绑定模型：可空；非空必须是存在的、ENABLED、CHAT 类型的 llm_model。
     * model_id 为字符串弱关联，先解析为 Long 再查（sys → llm 单向，见 CLAUDE.md）。
     */
    private void checkModel(String modelId) {
        if (!StringUtils.hasText(modelId)) {
            return;
        }
        Long modelIdLong;
        try {
            modelIdLong = Long.valueOf(modelId);
        } catch (NumberFormatException e) {
            throw new SystemException(SystemErrorCode.APP_MODEL_INVALID, "模型 id 非法: " + modelId);
        }
        ModelVO model = modelService.getById(modelIdLong);
        if (model == null || !"ENABLED".equals(model.getStatus()) || !"CHAT".equals(model.getModelType())) {
            throw new SystemException(SystemErrorCode.APP_MODEL_INVALID, "模型不存在/已停用/非对话类型: id=" + modelId);
        }
    }

    /** 实体转 VO（私有，不散落到别处） */
    private AppVO toVO(App app) {
        AppVO vo = new AppVO();
        copyToVO(app, vo);
        return vo;
    }

    /** 公共字段拷贝 + 模型展示名回查（模型被删/未配置则为空） */
    private void copyToVO(App app, AppVO vo) {
        vo.setId(app.getId());
        vo.setAppCode(app.getAppCode());
        vo.setName(app.getName());
        vo.setDescription(app.getDescription());
        vo.setAppType(app.getAppType());
        vo.setModelId(app.getModelId());
        vo.setKbIds(app.getKbIds());
        vo.setWfDefinitionId(app.getWfDefinitionId());
        vo.setStatus(app.getStatus());
        vo.setCreateTime(app.getCreateTime());
        vo.setUpdateTime(app.getUpdateTime());
        if (StringUtils.hasText(app.getModelId())) {
            try {
                ModelVO model = modelService.getById(Long.valueOf(app.getModelId()));
                if (model != null) {
                    vo.setModelName(model.getName());
                }
            } catch (NumberFormatException e) {
                // 历史脏数据（非数字 model_id）只不回填展示名，不影响列表
            }
        }
    }
}
