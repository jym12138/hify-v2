package com.hify.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hify.chat.domain.ChatMessageReference;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 引用溯源快照 Mapper（表 chat_message_reference，只增）。
 */
public interface ChatMessageReferenceMapper extends BaseMapper<ChatMessageReference> {

    /**
     * 批量插入引用快照。
     *
     * <p>自定义 XML 不走 MyBatis-Plus 的主键分配与公共字段自动填充，
     * id / createTime 由调用方显式赋值（同 kb_segment 批量插入的约定）。</p>
     */
    int insertBatch(@Param("list") List<ChatMessageReference> list);
}
