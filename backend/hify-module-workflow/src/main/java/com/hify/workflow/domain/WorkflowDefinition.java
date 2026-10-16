package com.hify.workflow.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.Map;

/**
 * 工作流定义实体（表 wf_definition）。
 *
 * <p>{@code graph_json} 存 LogicFlow 画布 {@code {"nodes":[...],"edges":[...]}}，是 opaque 透传的大字段：
 * CRUD 只做结构校验，不解析节点语义（解析属执行引擎职责，见 tech-solutions §2.3）。
 * 列表接口不返回该字段（db-standards §4.1）。</p>
 *
 * <p>{@code app_id} 为 sys_app.id 弱关联：依赖图不允许 workflow → system，故不校验应用是否存在，
 * 与 chat_conversation.app_id 同口径。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "wf_definition", autoResultMap = true)
public class WorkflowDefinition extends BaseEntity {

    /** 归属应用（sys_app.id，弱关联无物理外键） */
    private Long appId;

    /** 工作流名称 */
    private String name;

    /** 画布定义（jsonb，大字段）：{"nodes":[...],"edges":[...]} */
    @TableField(value = "graph_json", typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> graphJson;

    /** 修订号：graph_json 每次变更 +1，新建为 1 */
    private Integer version;

    /** 状态（存枚举 name）：DRAFT / PUBLISHED */
    private String status;
}
