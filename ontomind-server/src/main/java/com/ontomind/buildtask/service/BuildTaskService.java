package com.ontomind.buildtask.service;

import com.ontomind.buildtask.model.BuildTask;

import java.util.List;
import java.util.Map;

/**
 * 构建任务服务接口
 */
public interface BuildTaskService {

    /**
     * 创建并触发构建任务
     */
    BuildTask create(BuildTask buildTask);

    /**
     * 查询所有构建任务
     */
    List<BuildTask> findAll();

    /**
     * 根据ID查询构建任务
     */
    BuildTask findById(String id);

    /**
     * 获取任务进度
     */
    Map<String, Object> getProgress(String id);

    /**
     * 取消构建任务
     */
    BuildTask cancel(String id);
}
