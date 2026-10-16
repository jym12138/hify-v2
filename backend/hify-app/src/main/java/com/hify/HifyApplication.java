package com.hify;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * hify 启动类。
 *
 * <p>scanBasePackages 指定 {@code com.hify}，使所有模块的组件（controller/service/mapper/config）
 * 都能被扫描装配；业务模块通过 hify-app 的依赖传递进入 classpath。</p>
 */
@SpringBootApplication(scanBasePackages = "com.hify")
public class HifyApplication {

    public static void main(String[] args) {
        SpringApplication.run(HifyApplication.class, args);
    }
}
