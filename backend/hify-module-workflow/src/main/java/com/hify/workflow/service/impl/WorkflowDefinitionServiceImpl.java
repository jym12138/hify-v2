package com.hify.workflow.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.result.PageResult;
import com.hify.workflow.domain.WorkflowDefinition;
import com.hify.workflow.domain.WorkflowInstance;
import com.hify.workflow.dto.request.WorkflowDefinitionCreateRequest;
import com.hify.workflow.dto.request.WorkflowDefinitionQuery;
import com.hify.workflow.dto.request.WorkflowDefinitionUpdateRequest;
import com.hify.workflow.dto.response.WorkflowDefinitionDetailVO;
import com.hify.workflow.dto.response.WorkflowDefinitionVO;
import com.hify.workflow.enums.WorkflowDefinitionStatusEnum;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.exception.WorkflowException;
import com.hify.workflow.mapper.WorkflowDefinitionMapper;
import com.hify.workflow.mapper.WorkflowInstanceMapper;
import com.hify.workflow.service.WorkflowDefinitionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 工作流定义管理实现。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowDefinitionServiceImpl extends ServiceImpl<WorkflowDefinitionMapper, WorkflowDefinition>
        implements WorkflowDefinitionService {

    /** 画布 JSON 的两个固定顶层键（前后端约定，见 tech-solutions §2.3） */
    private static final String NODES = "nodes";
    private static final String EDGES = "edges";

    /** 新建定义的初始修订号（与 wf_definition.version 默认值一致） */
    private static final int INITIAL_VERSION = 1;

    private final WorkflowInstanceMapper workflowInstanceMapper;

    @Override
    public PageResult<WorkflowDefinitionVO> pageDefinitions(WorkflowDefinitionQuery query) {
        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();

        LambdaQueryWrapper<WorkflowDefinition> wrapper = new LambdaQueryWrapper<>();
        // 列表不取 graph_json 大字段（db-standards §4.1）
        wrapper.select(WorkflowDefinition::getId, WorkflowDefinition::getAppId, WorkflowDefinition::getName,
                WorkflowDefinition::getVersion, WorkflowDefinition::getStatus, WorkflowDefinition::getCreateBy,
                WorkflowDefinition::getCreateTime, WorkflowDefinition::getUpdateTime);
        wrapper.eq(query.getAppId() != null, WorkflowDefinition::getAppId, query.getAppId());
        wrapper.like(StringUtils.hasText(query.getKeyword()), WorkflowDefinition::getName, query.getKeyword());
        wrapper.eq(StringUtils.hasText(query.getStatus()), WorkflowDefinition::getStatus, query.getStatus());
        wrapper.orderByDesc(WorkflowDefinition::getUpdateTime);

        Page<WorkflowDefinition> result = page(new Page<>(page, pageSize), wrapper);
        List<WorkflowDefinitionVO> list = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkflowDefinitionDetailVO create(WorkflowDefinitionCreateRequest request) {
        Map<String, Object> graphJson = request.getGraphJson() == null ? emptyGraph() : request.getGraphJson();
        checkGraph(graphJson);

        WorkflowDefinition definition = new WorkflowDefinition();
        definition.setAppId(request.getAppId());
        definition.setName(request.getName());
        definition.setGraphJson(graphJson);
        definition.setVersion(INITIAL_VERSION);
        definition.setStatus(WorkflowDefinitionStatusEnum.DRAFT.name());
        save(definition);

        log.info("创建工作流: id={}, appId={}, name={}", definition.getId(), definition.getAppId(),
                definition.getName());
        return toDetailVO(definition);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkflowDefinitionDetailVO update(Long id, WorkflowDefinitionUpdateRequest request) {
        WorkflowDefinition definition = getExisting(id);
        if (StringUtils.hasText(request.getStatus())) {
            checkStatus(request.getStatus());
            definition.setStatus(request.getStatus());
        }
        definition.setName(request.getName());

        // graphJson 不传 = 保持原图（支持只改名的请求）；传了且内容有变才落库并涨修订号
        Map<String, Object> graphJson = request.getGraphJson();
        if (graphJson != null && !Objects.equals(definition.getGraphJson(), graphJson)) {
            checkGraph(graphJson);
            definition.setGraphJson(graphJson);
            definition.setVersion(currentVersion(definition) + 1);
            log.info("工作流画布变更: id={}, version={}", id, definition.getVersion());
        }
        updateById(definition);
        return toDetailVO(definition);
    }

    @Override
    public WorkflowDefinitionDetailVO getDetail(Long id) {
        return toDetailVO(getExisting(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        WorkflowDefinition definition = getExisting(id);
        removeById(definition.getId());
        // 运行实例是该定义的历史，定义删除后已不可达 → 一并逻辑删；
        // 节点执行记录是只增日志表（无 deleted 列），保留，由保留策略物理清理（db-standards §3.2）
        int instances = workflowInstanceMapper.delete(new LambdaQueryWrapper<WorkflowInstance>()
                .eq(WorkflowInstance::getDefinitionId, id));
        log.info("删除工作流: id={}, name={}, 一并逻辑删实例={}", id, definition.getName(), instances);
    }

    private WorkflowDefinition getExisting(Long id) {
        WorkflowDefinition definition = getById(id);
        if (definition == null) {
            throw new WorkflowException(WorkflowErrorCode.DEFINITION_NOT_FOUND, "工作流不存在: id=" + id);
        }
        return definition;
    }

    /**
     * 画布结构校验：必须是对象且 nodes / edges 均为数组。
     *
     * <p>只做形状校验，不校验节点语义（节点类型是否已知、边是否连到存在的节点等），
     * 那些属执行引擎职责——画布允许存在「未接完的草稿」。</p>
     */
    private void checkGraph(Map<String, Object> graphJson) {
        if (!(graphJson.get(NODES) instanceof List) || !(graphJson.get(EDGES) instanceof List)) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_INVALID,
                    "工作流图结构非法：nodes=" + describe(graphJson.get(NODES))
                            + ", edges=" + describe(graphJson.get(EDGES)));
        }
    }

    private void checkStatus(String status) {
        for (WorkflowDefinitionStatusEnum value : WorkflowDefinitionStatusEnum.values()) {
            if (value.name().equals(status)) {
                return;
            }
        }
        throw new WorkflowException(WorkflowErrorCode.DEFINITION_STATUS_INVALID, "工作流状态非法: status=" + status);
    }

    /** 空画布：新建工作流默认给一份空图，前端画布无需处理 null */
    private Map<String, Object> emptyGraph() {
        Map<String, Object> graphJson = new HashMap<>();
        graphJson.put(NODES, List.of());
        graphJson.put(EDGES, List.of());
        return graphJson;
    }

    private int currentVersion(WorkflowDefinition definition) {
        return definition.getVersion() == null ? 0 : definition.getVersion();
    }

    private String describe(Object value) {
        return value == null ? "null" : value.getClass().getSimpleName();
    }

    private WorkflowDefinitionVO toVO(WorkflowDefinition definition) {
        WorkflowDefinitionVO vo = new WorkflowDefinitionVO();
        vo.setId(definition.getId());
        vo.setAppId(definition.getAppId());
        vo.setName(definition.getName());
        vo.setVersion(definition.getVersion());
        vo.setStatus(definition.getStatus());
        vo.setCreateBy(definition.getCreateBy());
        vo.setCreateTime(definition.getCreateTime());
        vo.setUpdateTime(definition.getUpdateTime());
        return vo;
    }

    private WorkflowDefinitionDetailVO toDetailVO(WorkflowDefinition definition) {
        WorkflowDefinitionDetailVO vo = new WorkflowDefinitionDetailVO();
        vo.setId(definition.getId());
        vo.setAppId(definition.getAppId());
        vo.setName(definition.getName());
        vo.setGraphJson(definition.getGraphJson());
        vo.setVersion(definition.getVersion());
        vo.setStatus(definition.getStatus());
        vo.setCreateBy(definition.getCreateBy());
        vo.setUpdateBy(definition.getUpdateBy());
        vo.setCreateTime(definition.getCreateTime());
        vo.setUpdateTime(definition.getUpdateTime());
        return vo;
    }
}
