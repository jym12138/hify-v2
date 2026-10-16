package com.hify.knowledge.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 知识库文档实体（表 kb_document）。
 *
 * <p>解析状态机：PENDING → PROCESSING → SUCCESS / FAILED（异步任务，见 tech-solutions §3.2）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kb_document")
public class Document extends BaseEntity {

    /** 所属知识库（kb_knowledge_base.id，弱关联无物理外键） */
    private Long kbId;

    /** 文档名（用户原始文件名，展示用） */
    private String name;

    /** 本地磁盘相对路径（FileStorage 生成，UUID 命名） */
    private String filePath;

    /** 文档类型：docx / pdf / md / txt */
    private String fileType;

    /** 文件字节数 */
    private Long fileSize;

    /** 解析状态（存 DocumentStatusEnum name） */
    private String status;

    /** 解析失败原因（截断后入库） */
    private String errorMsg;
}
