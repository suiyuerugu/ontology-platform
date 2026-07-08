package com.ontomind.instantiation.repository;

import com.ontomind.instantiation.model.InstantiationTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface InstantiationTaskRepository extends JpaRepository<InstantiationTask, String> {

    List<InstantiationTask> findByTenantId(String tenantId);

    List<InstantiationTask> findByOntologyId(String ontologyId);

    List<InstantiationTask> findByTenantIdAndStatus(String tenantId, InstantiationTask.TaskStatus status);

    List<InstantiationTask> findByOntologyIdAndStatus(String ontologyId, InstantiationTask.TaskStatus status);

    List<InstantiationTask> findByOntologyIdAndStatusOrderByVersionDesc(String ontologyId, InstantiationTask.TaskStatus status);

    long countByOntologyIdAndStatus(String ontologyId, InstantiationTask.TaskStatus status);
}
