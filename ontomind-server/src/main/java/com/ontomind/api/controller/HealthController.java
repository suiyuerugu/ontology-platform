package com.ontomind.api.controller;

import com.ontomind.common.response.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查控制器
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "系统监控", description = "健康检查和系统状态")
public class HealthController {

    @Autowired(required = false)
    private org.springframework.boot.info.BuildProperties buildProperties;

    /**
     * 健康检查
     */
    @GetMapping("/health")
    @Operation(summary = "健康检查", description = "检查系统健康状态")
    public Result<Map<String, Object>> health() {
        Map<String, Object> health = new LinkedHashMap<>();
        health.put("status", "UP");
        health.put("timestamp", LocalDateTime.now().toString());
        health.put("service", "OntoMind");
        if (buildProperties != null) {
            health.put("version", buildProperties.getVersion());
        } else {
            health.put("version", "1.0.0-SNAPSHOT");
        }
        health.put("message", "OntoMind 智能本体平台运行正常");
        return Result.success(health);
    }
}
