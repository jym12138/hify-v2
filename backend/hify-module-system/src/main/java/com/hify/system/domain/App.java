package com.hify.system.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 应用实体（表 sys_app，对话型 / 工作流型）。
 *
 * <p>跨模块弱关联：model_id 存 llm_model.id 字符串（sys → llm 单向校验，不联表）；
 * kb_ids 存知识库 id 数组（jsonb，不校验存在性）；wf_definition_id 存工作流定义 id
 * （不校验存在性、不校验发布状态——system → workflow 不在允许的依赖方向里）；
 * 均无物理外键（见 docs/db-standards.md）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "sys_app", autoResultMap = true)
public class App extends BaseEntity {

    /** 应用唯一编码（API Key 嵌入/开放接口路由用；创建后不可改） */
    private String appCode;

    /** 应用名称 */
    private String name;

    /** 描述 */
    private String description;

    /** 应用类型（存枚举 name）：CHAT（对话型，绑模型 + 知识库）/ WORKFLOW（工作流型，绑一个工作流定义）；创建后不可改 */
    private String appType;

    /** 绑定对话模型 id（llm_model.id 字符串弱关联；空 = 未配置，对话不可用） */
    private String modelId;

    /** 系统提示词模板（RAG 拼 prompt 用；大字段，列表接口不返回） */
    private String promptTemplate;

    /** 绑定的知识库 id 数组（jsonb，弱关联；空 = 不启用 RAG） */
    @TableField(value = "kb_ids", typeHandler = JacksonTypeHandler.class)
    private List<Long> kbIds;

    /** 绑定的工作流定义 id（wf_definition.id 弱关联；仅 appType=WORKFLOW 时有意义，空 = 未绑定） */
    private Long wfDefinitionId;

    /** 状态（存枚举 name）：ENABLED / DISABLED */
    private String status;
}
