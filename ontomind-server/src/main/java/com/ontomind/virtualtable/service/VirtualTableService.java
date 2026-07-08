package com.ontomind.virtualtable.service;

import com.ontomind.virtualtable.model.VirtualTable;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.Map;

/**
 * 虚拟表服务接口
 */
public interface VirtualTableService {

    VirtualTable create(VirtualTable virtualTable);

    VirtualTable getById(String id);

    List<VirtualTable> list(String tenantId);

    Page<VirtualTable> listPaged(String tenantId, int page, int size);

    VirtualTable update(String id, VirtualTable virtualTable);

    void delete(String id);

    VirtualTable mapOntology(String id, String targetObjectType, String fieldMappingsJson, String linkMappingsJson);

    Map<String, Object> queryData(String id, Map<String, Object> filter, int page, int size);

    /**
     * 执行SQL查询
     * @param id 虚拟表ID
     * @param sqlQuery SQL查询语句
     * @param parameters 查询参数
     * @return 查询结果
     */
    Map<String, Object> executeSqlQuery(String id, String sqlQuery, Map<String, Object> parameters);
}
