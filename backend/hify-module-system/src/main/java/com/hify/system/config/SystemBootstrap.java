package com.hify.system.config;

import com.hify.system.domain.User;
import com.hify.system.enums.UserRoleEnum;
import com.hify.system.enums.UserStatusEnum;
import com.hify.system.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 首次启动播种：用户表为空时创建初始管理员 admin（admin/admin123）。
 *
 * <p>Java 播种而非 SQL 里写死 hash，复用同一 BCrypt 编码器、幂等；请登录后尽快修改密码。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SystemBootstrap implements ApplicationRunner {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(ApplicationArguments args) {
        if (userMapper.selectCount(null) > 0) {
            return;
        }
        User admin = new User();
        admin.setUsername("admin");
        admin.setPassword(passwordEncoder.encode("admin123"));
        admin.setNickname("管理员");
        admin.setRole(UserRoleEnum.ADMIN.name());
        admin.setStatus(UserStatusEnum.ENABLED.name());
        userMapper.insert(admin);
        log.warn("已创建初始管理员账号 admin / admin123，请登录后尽快修改密码");
    }
}
