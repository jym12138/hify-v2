package com.hify.knowledge.service;

import com.hify.common.result.PageResult;
import com.hify.knowledge.dto.request.DocumentQuery;
import com.hify.knowledge.dto.response.DocumentVO;
import org.springframework.web.multipart.MultipartFile;

/**
 * 知识库文档业务（上传 → 落盘 → 异步解析）。
 */
public interface DocumentService {

    /** 上传文档（校验知识库与格式，落盘后触发异步解析，返回 PENDING 状态的文档） */
    DocumentVO upload(Long kbId, MultipartFile file);

    /** 分页查询（知识库维度） */
    PageResult<DocumentVO> pageDocuments(DocumentQuery query);

    /** 详情（含分段数） */
    DocumentVO getDetail(Long id);

    /** 删除（逻辑删文档 + 物理删分段 + 删除磁盘文件） */
    void delete(Long id);

    /** 重新解析（清空旧分段后重跑异步链路；解析中不允许） */
    void reparse(Long id);
}
