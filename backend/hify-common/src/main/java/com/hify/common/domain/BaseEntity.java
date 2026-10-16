package com.hify.common.domain;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 实体公共字段基类，所有业务实体继承本类。
 *
 * <ul>
 *   <li>id：雪花主键（ASSIGN_ID，bigint）</li>
 *   <li>create_time：插入时由 MyMetaObjectHandler 自动填充</li>
 *   <li>update_time：插入/更新时自动填充</li>
 *   <li>create_by / update_by：审计人（登录态下由 sa-token 填充，异步任务无登录态时留空）</li>
 *   <li>deleted：逻辑删除标记（0 未删 / 1 已删）</li>
 * </ul>
 *
 * <p>子类需加 {@code @EqualsAndHashCode(callSuper = true)}（见 code-organization §6.4）。</p>
 */
@Data
public abstract class BaseEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键（雪花 ID） */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 创建人（插入时自动填充，无登录态为 null） */
    @TableField(fill = FieldFill.INSERT)
    private Long createBy;

    /** 创建时间（插入时自动填充） */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /** 更新人（插入/更新时自动填充，无登录态为 null） */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updateBy;

    /** 更新时间（插入/更新时自动填充） */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 / 1 已删 */
    @TableLogic
    @TableField("deleted")
    private Integer deleted;
}
