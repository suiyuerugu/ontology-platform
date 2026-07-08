package com.ontomind.buildtask.controller;

import com.ontomind.buildtask.model.BuildTask;
import com.ontomind.buildtask.service.BuildTaskService;
import com.ontomind.common.response.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 构建任务控制器
 */
@RestController
@RequestMapping("/api/v1/build-tasks")
@RequiredArgsConstructor
@Tag(name = "构建任务管理", description = "本体构建任务的创建、查询和取消")
public class BuildTaskController {

    private final BuildTaskService buildTaskService;

    @PostMapping
    @Operation(summary = "触发构建任务", description = "创建并触发一个新的本体构建任务")
    public Result<BuildTask> create(@Valid @RequestBody BuildTask buildTask) {
        return Result.success(buildTaskService.create(buildTask));
    }

    @GetMapping
    @Operation(summary = "查询所有构建任务", description = "获取构建任务列表")
    public Result<List<BuildTask>> findAll() {
        return Result.success(buildTaskService.findAll());
    }

    @GetMapping("/{taskId}")
    @Operation(summary = "查询构建任务详情", description = "根据ID获取构建任务详细信息")
    public Result<BuildTask> findById(@PathVariable String taskId) {
        return Result.success(buildTaskService.findById(taskId));
    }

    @GetMapping("/{taskId}/progress")
    @Operation(summary = "获取任务进度", description = "获取构建任务的实时进度信息")
    public Result<Map<String, Object>> getProgress(@PathVariable String taskId) {
        return Result.success(buildTaskService.getProgress(taskId));
    }

    @PostMapping("/{taskId}/cancel")
    @Operation(summary = "取消构建任务", description = "取消正在运行或等待中的构建任务")
    public Result<BuildTask> cancel(@PathVariable String taskId) {
        return Result.success(buildTaskService.cancel(taskId));
    }
}
