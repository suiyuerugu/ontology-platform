package com.ontomind.skill.controller;

import com.ontomind.skill.model.Skill;
import com.ontomind.skill.service.SkillService;
import com.ontomind.common.response.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 技能管理控制器
 */
@RestController
@RequestMapping("/api/v1/skills")
@RequiredArgsConstructor
@Tag(name = "技能管理", description = "技能的增删改查及执行")
public class SkillController {

    private final SkillService skillService;

    @PostMapping
    @Operation(summary = "创建技能", description = "新增一个技能定义")
    public Result<Skill> create(@Valid @RequestBody Skill skill) {
        return Result.success(skillService.create(skill));
    }

    @GetMapping
    @Operation(summary = "查询所有技能", description = "获取技能列表")
    public Result<List<Skill>> findAll() {
        return Result.success(skillService.findAll());
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询技能详情", description = "根据ID获取技能详细信息")
    public Result<Skill> findById(@PathVariable String id) {
        return Result.success(skillService.findById(id));
    }

    @GetMapping("/ontology/{ontologyId}")
    @Operation(summary = "根据本体查询技能", description = "获取指定本体下的所有技能")
    public Result<List<Skill>> findByOntologyId(@PathVariable String ontologyId) {
        return Result.success(skillService.findByOntologyId(ontologyId));
    }

    @PutMapping("/{id}")
    @Operation(summary = "更新技能", description = "更新技能定义")
    public Result<Skill> update(@PathVariable String id, @Valid @RequestBody Skill skill) {
        return Result.success(skillService.update(id, skill));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除技能", description = "删除指定技能")
    public Result<Void> delete(@PathVariable String id) {
        skillService.delete(id);
        return Result.success();
    }

    @PostMapping("/{id}/execute")
    @Operation(summary = "执行技能", description = "执行指定技能")
    public Result<Map<String, Object>> execute(@PathVariable String id, @RequestBody Map<String, Object> input) {
        return Result.success(skillService.execute(id, input));
    }
}
