package com.ontomind.workflow.config;

import org.springframework.context.annotation.Configuration;

/**
 * LiteFlow 工作流编排配置
 * 暂时禁用，因依赖问题
 */
@Configuration
public class LiteFlowConfig {
    // 暂时禁用LiteFlow配置，因依赖不可用
    /*
    import com.yomahub.liteflow.core.FlowExecutor;
    import com.yomahub.liteflow.core.FlowExecutorHolder;
    import com.yomahub.liteflow.property.LiteflowConfig;
    import com.yomahub.liteflow.spring.SpringAware;
    import org.springframework.context.annotation.Bean;
    import org.springframework.context.annotation.DependsOn;

    @Bean
    public LiteflowConfig liteflowConfig() {
        LiteflowConfig config = new LiteflowConfig();
        // 规则文件路径，支持EL规则文件和JSON/YAML格式
        config.setRuleSource("config/flow.el.xml");
        // 是否开启监控
        config.setEnableLog(true);
        config.setPrintBanner(true);
        // 是否开启组件参数验证
        config.setParseOnStart(true);
        // 重试次数
        config.setRetryCount(3);
        // 线程池配置
        config.setWhenMaxWaitSeconds(15);
        config.setWhenMaxWorkers(10);
        config.setWhenQueueLimit(512);
        return config;
    }

    @Bean
    @DependsOn("liteflowConfig")
    public FlowExecutor flowExecutor(LiteflowConfig liteflowConfig) {
        // 初始化SpringAware
        SpringAware springAware = new SpringAware();
        springAware.setLiteflowConfig(liteflowConfig);

        // 创建并持有FlowExecutor
        FlowExecutor flowExecutor = FlowExecutorHolder.loadInstance(liteflowConfig);
        return flowExecutor;
    }
    */
}