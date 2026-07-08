package com.ontomind.virtualtable.repository;

import com.ontomind.virtualtable.model.VirtualTable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 虚拟表 Repository
 */
@Repository
public interface VirtualTableRepository extends JpaRepository<VirtualTable, String> {
    List<VirtualTable> findByTenantId(String tenantId);
    List<VirtualTable> findByDatasourceId(String datasourceId);
}
