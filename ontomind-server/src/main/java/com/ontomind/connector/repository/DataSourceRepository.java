package com.ontomind.connector.repository;

import com.ontomind.connector.model.DataSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 数据源 Repository
 */
@Repository
public interface DataSourceRepository extends JpaRepository<DataSource, String> {

    List<DataSource> findByTenantIdAndType(String tenantId, DataSource.ConnectorType type);

    Page<DataSource> findByTenantId(String tenantId, Pageable pageable);

    /**
     * 统计指定租户和类型的数据源数量
     */
    long countByTenantIdAndType(String tenantId, DataSource.ConnectorType type);
}
