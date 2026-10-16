package com.hify.framework.handler;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import org.apache.ibatis.reflection.MetaObject;

import java.time.LocalDateTime;

/**
 * 公共字段自动填充：create_time / update_time + create_by / update_by（审计人）。
 *
 * <p>配合 BaseEntity 的 @TableField(fill = ...) 使用：insert 时填 create_time + update_time，
 * update 时只填 update_time。strict* 方法在匹配 fill 策略后无条件覆盖，保证 update_time 每次更新。</p>
 *
 * <p>审计人取自 sa-token 登录态（StpUtil）；异步任务/后台无登录态时留空，不抛异常。</p>
 */
public class MyMetaObjectHandler implements MetaObjectHandler {

    @Override
    public void insertFill(MetaObject metaObject) {
        LocalDateTime now = LocalDateTime.now();
        this.strictInsertFill(metaObject, "createTime", LocalDateTime.class, now);
        this.strictInsertFill(metaObject, "updateTime", LocalDateTime.class, now);

        Long userId = currentUserId();
        if (userId != null) {
            this.strictInsertFill(metaObject, "createBy", Long.class, userId);
            this.strictInsertFill(metaObject, "updateBy", Long.class, userId);
        }
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        // strictUpdateFill 带「当前值为 null 才填」的守卫（strictFillStrategy），
        // load-then-updateById 的更新路径下 update_time 永不刷新；
        // 按类注释「无条件覆盖」语义改用 setFieldValByName。
        this.setFieldValByName("updateTime", LocalDateTime.now(), metaObject);

        Long userId = currentUserId();
        if (userId != null) {
            this.setFieldValByName("updateBy", userId, metaObject);
        }
    }

    /** 当前登录用户 id；无登录态返回 null（异步任务、系统内部写入等场景） */
    private Long currentUserId() {
        try {
            if (!StpUtil.isLogin()) {
                return null;
            }
            return StpUtil.getLoginIdAsLong();
        } catch (Exception e) {
            // 登录 id 非数字等异常场景：留空审计人，不阻断写库
            return null;
        }
    }
}
