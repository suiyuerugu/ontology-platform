package com.ontomind.workflow.component;

import lombok.extern.slf4j.Slf4j;

/**
 * 规则加载组件
 * 暂时禁用，因LiteFlow依赖问题
 */
@Slf4j
// @LiteflowComponent("ruleLoader")
public class RuleLoaderComponent {
    // 暂时禁用，因LiteFlow依赖不可用
    /*
    import com.yomahub.liteflow.annotation.LiteflowComponent;
    import com.yomahub.liteflow.core.NodeComponent;
    import java.util.Arrays;
    import java.util.HashMap;
    import java.util.Map;

    extends NodeComponent {

    @Override
    public void process() {
        log.info("规则加载组件开始执行");

        try {
            Map<String, Object> contextData = this.getContextBean(Map.class);
            String[] ruleIds = (String[]) contextData.get("ruleIds");

            log.info("加载规则: {}", Arrays.toString(ruleIds));

            // 模拟规则加载逻辑
            Thread.sleep(100);

            // 模拟加载的规则
            Map<String, Object>[] rules = new Map[ruleIds.length];
            for (int i = 0; i < ruleIds.length; i++) {
                rules[i] = createRule(ruleIds[i]);
            }

            // 将规则放入上下文
            contextData.put("loadedRules", rules);
            contextData.put("ruleLoadStatus", "SUCCESS");
            contextData.put("loadedRuleCount", rules.length);

            log.info("规则加载完成: 共加载 {} 个规则", rules.length);

            this.setResult("规则加载成功");

        } catch (Exception e) {
            log.error("规则加载失败", e);
            throw new RuntimeException("规则加载失败: " + e.getMessage(), e);
        }
    }

    private Map<String, Object> createRule(String ruleId) {
        Map<String, Object> rule = new HashMap<>();
        rule.put("id", ruleId);
        rule.put("name", "规则-" + ruleId);
        rule.put("type", "CONDITION");
        rule.put("condition", "温度 > 30");
        rule.put("action", "启动空调");
        rule.put("priority", "MEDIUM");
        rule.put("status", "ACTIVE");
        return rule;
    }

    @Override
    public boolean isAccess() {
        // 检查是否有规则ID
        Map<String, Object> contextData = this.getContextBean(Map.class);
        return contextData != null && contextData.containsKey("ruleIds");
    }
    */
}