package com.hify.workflow.domain;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 工作流节点执行记录实体（表 wf_node_exec）：行只增、不逻辑删除，行内允许一次终态跃迁。
 *
 * <p>按 db-standards §3.2 只增日志表口径，本实体<b>不继承 BaseEntity</b>：表里只有
 * {@code id} + {@code create_time}，没有 update_time / deleted（逻辑删除对只增表无意义且拖累索引）。
 * 清理依赖保留策略物理删除。</p>
 *
 * <p><b>唯一允许的一次跃迁</b>：节点开始插一条 {@code RUNNING} 行（此时 {@code input_json} 为空），
 * 节点结束时把该行回写为终态并补上「变量已解析后的入参 + 输出 + 耗时」。除此之外任何字段都不再改动
 * —— 这样才能从这张表还原出「每个节点当时到底收到什么、吐出了什么」。</p>
 */
@Data
@TableName(value = "wf_node_exec", autoResultMap = true)
public class WorkflowNodeExec implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 归属运行实例（wf_instance.id） */
    private Long instanceId;

    /** 图内节点 id（graph_json.nodes[].id） */
    private String nodeId;

    /** 节点类型：start/end/llm/knowledge_retrieval/branch/aggregate/http/code */
    private String nodeType;

    /** 状态（存枚举 name）：RUNNING / SUCCESS / FAILED / CANCELLED */
    private String status;

    /** 节点入参（变量已解析后的实际值，jsonb，大字段） */
    @TableField(value = "input_json", typeHandler = JacksonTypeHandler.class)
    private Object inputJson;

    /** 节点输出（jsonb，大字段） */
    @TableField(value = "output_json", typeHandler = JacksonTypeHandler.class)
    private Object outputJson;

    /** 失败原因（成功为 null） */
    private String errorMsg;

    /** 开始时间 */
    private LocalDateTime startTime;

    /** 结束时间 */
    private LocalDateTime endTime;

    /** 创建时间（插入时由 MyMetaObjectHandler 自动填充） */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
