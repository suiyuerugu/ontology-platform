package com.ontomind.connector.service;

import com.ontomind.connector.model.DataSource;
import com.ontomind.connector.model.TableSchema;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;

/**
 * 数据源服务接口
 */
public interface DataSourceService {

    DataSource create(DataSource dataSource);

    DataSource getById(String id);

    List<DataSource> list(String tenantId, String type);

    /**
     * 分页查询数据源列表
     * @param tenantId 租户ID
     * @param type 数据源类型（可选）
     * @param pageable 分页参数
     * @return 分页数据
     */
    Page<DataSource> list(String tenantId, String type, Pageable pageable);

    DataSource update(String id, DataSource dataSource);

    void delete(String id);

    ConnectionTestResult testConnection(String id);

    List<TableSchema> discoverTables(String id);

    TableSchema getTableSchema(String id, String tableName);

    record ConnectionTestResult(boolean connected, long latencyMs, String message) {}

    record TableDataResult(List<Map<String, Object>> rows, int total, List<String> columns) {}

    TableDataResult queryTableData(String id, String tableName, int page, int size);
}
