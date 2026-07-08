package com.ontomind.modelconfig.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.common.response.Result;
import com.ontomind.modelconfig.model.ModelConfig;
import com.ontomind.modelconfig.model.ModelProvider;
import com.ontomind.modelconfig.service.ModelConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/model-providers")
@RequiredArgsConstructor
@Tag(name = "模型管理", description = "LLM 供应商和模型配置管理")
public class ModelProviderController {

    private final ModelConfigService modelConfigService;

    @GetMapping
    @Operation(summary = "获取所有供应商")
    public Result<List<ModelProvider>> findAll() {
        return Result.success(modelConfigService.findAllProviders());
    }

    @GetMapping("/active")
    @Operation(summary = "获取所有启用的供应商")
    public Result<List<ModelProvider>> findActive() {
        return Result.success(modelConfigService.findActiveProviders());
    }

    @GetMapping("/{id}")
    @Operation(summary = "获取供应商详情")
    public Result<ModelProvider> findById(@PathVariable String id) {
        return Result.success(modelConfigService.findProviderById(id));
    }

    @PostMapping
    @Operation(summary = "创建供应商")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<ModelProvider> create(@RequestBody ModelProvider provider) {
        return Result.success(modelConfigService.createProvider(provider));
    }

    @PutMapping("/{id}")
    @Operation(summary = "更新供应商")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<ModelProvider> update(@PathVariable String id, @RequestBody ModelProvider provider) {
        return Result.success(modelConfigService.updateProvider(id, provider));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除供应商")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Void> delete(@PathVariable String id) {
        modelConfigService.deleteProvider(id);
        return Result.success(null);
    }

    @PostMapping("/{id}/test")
    @Operation(summary = "测试供应商连接")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Map<String, Object>> testConnection(@PathVariable String id) {
        boolean success = modelConfigService.testConnection(id);
        return Result.success(Map.of("success", success, "message", success ? "连接成功" : "连接失败"));
    }

    @GetMapping("/{id}/models")
    @Operation(summary = "获取供应商下的模型列表")
    public Result<List<ModelConfig>> findModels(@PathVariable String id) {
        return Result.success(modelConfigService.findModelsByProvider(id));
    }
}

@RestController
@RequestMapping("/api/v1/model-configs")
@RequiredArgsConstructor
@Tag(name = "模型配置", description = "模型配置管理")
class ModelConfigController {

    private final ModelConfigService modelConfigService;
    private final ObjectMapper objectMapper;

    @PostMapping
    @Operation(summary = "添加模型配置")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<ModelConfig> create(@RequestBody ModelConfig config) {
        return Result.success(modelConfigService.createModelConfig(config));
    }

    @PutMapping("/{id}")
    @Operation(summary = "更新模型配置")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<ModelConfig> update(@PathVariable String id, @RequestBody ModelConfig config) {
        return Result.success(modelConfigService.updateModelConfig(id, config));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除模型配置")
    @PreAuthorize("hasRole('ADMIN')")
    public Result<Void> delete(@PathVariable String id) {
        modelConfigService.deleteModelConfig(id);
        return Result.success(null);
    }
}
