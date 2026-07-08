package com.ontomind;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * OntoMind 应用启动测试
 */
@SpringBootTest
@ActiveProfiles("dev")
class OntoMindApplicationTests {

    @Test
    void contextLoads() {
        // 验证 Spring 上下文是否正常加载
    }
}
