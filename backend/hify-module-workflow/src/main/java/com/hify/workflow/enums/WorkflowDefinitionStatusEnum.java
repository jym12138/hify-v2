package com.hify.workflow.enums;

/**
 * 工作流定义状态（存 {@link #name()} 字符串，见 db-standards 1.2）。
 */
public enum WorkflowDefinitionStatusEnum {

    /** 草稿：画布可自由编辑 */
    DRAFT,

    /** 已发布：画布定稿，可被运行（执行引擎按此状态放行） */
    PUBLISHED;
}
