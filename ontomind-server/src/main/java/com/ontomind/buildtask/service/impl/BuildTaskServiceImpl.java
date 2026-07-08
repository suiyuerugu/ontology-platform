package com.ontomind.buildtask.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.buildtask.model.BuildTask;
import com.ontomind.buildtask.repository.BuildTaskRepository;
import com.ontomind.buildtask.service.BuildTaskService;
import com.ontomind.common.exception.BusinessException;
import com.ontomind.common.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 构建任务服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BuildTaskServiceImpl implements BuildTaskService {

    private final BuildTaskRepository buildTaskRepository;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    public BuildTask create(BuildTask buildTask) {
        buildTask.setStatus(BuildTask.TaskStatus.PENDING);
        buildTask.setCreatedAt(LocalDateTime.now());

        BuildTask saved = buildTaskRepository.save(buildTask);

        // TODO: 异步触发 Agent 构建流程
        // 实际生产中应发送消息到 RocketMQ，由 Agent Worker 消费执行
        try {
            saved.setStatus(BuildTask.TaskStatus.RUNNING);
            saved.setStartedAt(LocalDateTime.now());
            saved.setProgressJson(objectMapper.writeValueAsString(Map.of(
                    "phase", "init",
                    "percent", 0,
                    "message", "任务已提交，等待执行..."
            )));
            saved = buildTaskRepository.save(saved);
        } catch (Exception e) {
            log.error("更新任务状态失败: {}", e.getMessage());
        }

        log.info("构建任务创建并触发: {} ({})", saved.getName(), saved.getId());
        return saved;
    }

    @Override
    public List<BuildTask> findAll() {
        return buildTaskRepository.findAll();
    }

    @Override
    public BuildTask findById(String id) {
        return buildTaskRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("构建任务", id));
    }

    @Override
    public Map<String, Object> getProgress(String id) {
        BuildTask task = findById(id);

        Map<String, Object> progress = new LinkedHashMap<>();
        progress.put("taskId", id);
        progress.put("taskName", task.getName());
        progress.put("status", task.getStatus().name());
        progress.put("startedAt", task.getStartedAt());
        progress.put("completedAt", task.getCompletedAt());
        progress.put("estimatedMinutes", task.getEstimatedMinutes());

        // 解析进度 JSON
        if (task.getProgressJson() != null) {
            try {
                progress.put("detail", objectMapper.readValue(task.getProgressJson(), Map.class));
            } catch (Exception e) {
                progress.put("detail", task.getProgressJson());
            }
        }

        return progress;
    }

    @Override
    @Transactional
    public BuildTask cancel(String id) {
        BuildTask task = findById(id);

        if (task.getStatus() == BuildTask.TaskStatus.COMPLETED) {
            throw new BusinessException("任务已完成，无法取消");
        }
        if (task.getStatus() == BuildTask.TaskStatus.CANCELLED) {
            throw new BusinessException("任务已取消");
        }

        task.setStatus(BuildTask.TaskStatus.CANCELLED);
        task.setCompletedAt(LocalDateTime.now());
        BuildTask saved = buildTaskRepository.save(task);

        log.info("构建任务已取消: {} ({})", saved.getName(), saved.getId());
        return saved;
    }
}
