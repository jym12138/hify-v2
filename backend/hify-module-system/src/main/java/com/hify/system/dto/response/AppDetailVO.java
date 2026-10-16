package com.hify.system.dto.response;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 应用详情出参：在 AppVO 基础上补充大字段 promptTemplate（仅详情/编辑回显返回）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AppDetailVO extends AppVO {

    /** 系统提示词模板 */
    private String promptTemplate;
}
