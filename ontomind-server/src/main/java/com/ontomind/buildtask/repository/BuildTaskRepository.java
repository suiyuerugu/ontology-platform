package com.ontomind.buildtask.repository;

import com.ontomind.buildtask.model.BuildTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 构建任务数据访问层
 */
@Repository
public interface BuildTaskRepository extends JpaRepository<BuildTask, String> {

    /**
     * 根据租户ID查找任务列表
     */
    List<BuildTask> findByTenantId(String tenantId);

    /**
     * 根据本体ID查找任务列表
     */
    List<BuildTask> findByOntologyId(String ontologyId);

    /**
     * 根据状态查找任务列表
     */
    List<BuildTask> findByStatus(BuildTask.TaskStatus status);
}
