package com.hify.framework.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.hify.framework.handler.MyMetaObjectHandler;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置：分页插件、公共字段自动填充。
 * 逻辑删除 / 主键策略等全局配置统一在 application.yml（mybatis-plus.*）中，避免两处维护。
 */
@Configuration
@MapperScan("com.hify.**.mapper")
public class MybatisPlusConfig {

    /**
     * 分页插件。单页上限 100，对应接口规范 pageSize 上限（code-organization §8.3）。
     * 注意：3.5.9+ 分页插件由 mybatis-plus-jsqlparser 提供，已在 framework 的 pom 引入。
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.POSTGRE_SQL);
        pagination.setMaxLimit(100L);
        interceptor.addInnerInterceptor(pagination);
        return interceptor;
    }

    /**
     * 公共字段自动填充：create_time / update_time。
     */
    @Bean
    public MetaObjectHandler metaObjectHandler() {
        return new MyMetaObjectHandler();
    }
}
