package com.hify.workflow.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 工作流运行实例实体（表 wf_instance），一次运行一行。
 *
 * <p>由执行引擎写入（本模块 CRUD 只读该表）。{@code input_json} / {@code output_json} 是
 * 大字段，列表接口不返回（db-standards §4.1），详情接口单独取。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "wf_instance", autoResultMap = true)
public class WorkflowInstance extends BaseEntity {

    /** 归属工作流定义（wf_definition.id） */
    private Long definitionId;

    /** 状态（存枚举 name）：RUNNING / SUCCESS / FAILED / CANCELLED */
    private String status;

    /** 运行入参（jsonb，大字段） */
    @TableField(value = "input_json", typeHandler = JacksonTypeHandler.class)
    private Object inputJson;

    /** 运行输出（jsonb，大字段）：结束节点的输出 */
    @TableField(value = "output_json", typeHandler = JacksonTypeHandler.class)
    private Object outputJson;

    /** 失败原因（成功为 null） */
    private String errorMsg;

    /** 开始时间 */
    private LocalDateTime startTime;

    /** 结束时间 */
    private LocalDateTime endTime;
}
