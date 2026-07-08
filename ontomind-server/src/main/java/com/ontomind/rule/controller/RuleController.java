package com.ontomind.rule.controller;

import com.ontomind.rule.model.BusinessRule;
import com.ontomind.rule.service.RuleService;
import com.ontomind.common.response.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 业务规则控制器
 */
@RestController
@RequestMapping("/api/v1/rules")
@RequiredArgsConstructor
@Tag(name = "业务规则管理", description = "业务规则的增删改查及状态管理")
public class RuleController {

    private final RuleService ruleService;

    @PostMapping
    @Operation(summary = "创建业务规则", description = "新增一条业务规则")
    public Result<BusinessRule> create(@Valid @RequestBody BusinessRule rule) {
        return Result.success(ruleService.create(rule));
    }

    @GetMapping
    @Operation(summary = "查询所有业务规则", description = "获取业务规则列表")
    public Result<List<BusinessRule>> findAll() {
        return Result.success(ruleService.findAll());
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询业务规则详情", description = "根据ID获取业务规则详细信息")
    public Result<BusinessRule> findById(@PathVariable String id) {
        return Result.success(ruleService.findById(id));
    }

    @GetMapping("/ontology/{ontologyId}")
    @Operation(summary = "根据本体查询规则", description = "获取指定本体下的所有业务规则")
    public Result<List<BusinessRule>> findByOntologyId(@PathVariable String ontologyId) {
        return Result.success(ruleService.findByOntologyId(ontologyId));
    }

    @PutMapping("/{id}")
    @Operation(summary = "更新业务规则", description = "更新业务规则定义")
    public Result<BusinessRule> update(@PathVariable String id, @Valid @RequestBody BusinessRule rule) {
        return Result.success(ruleService.update(id, rule));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除业务规则", description = "删除指定业务规则")
    public Result<Void> delete(@PathVariable String id) {
        ruleService.delete(id);
        return Result.success();
    }

    @PostMapping("/{id}/activate")
    @Operation(summary = "激活业务规则", description = "将规则状态设置为活跃")
    public Result<BusinessRule> activate(@PathVariable String id) {
        return Result.success(ruleService.activate(id));
    }

    @PostMapping("/{id}/deactivate")
    @Operation(summary = "停用业务规则", description = "将规则状态设置为草稿")
    public Result<BusinessRule> deactivate(@PathVariable String id) {
        return Result.success(ruleService.deactivate(id));
    }

    @GetMapping("/swrl-count")
    @Operation(summary = "统计SWRL规则数量", description = "获取数据库中SWRL类型规则的总数")
    public Result<Long> getSwrlRuleCount() {
        return Result.success(ruleService.countSwrlRules());
    }
}
