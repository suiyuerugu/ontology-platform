package com.ontomind.virtualtable.service.impl;

import com.ontomind.common.exception.NotFoundException;
import com.ontomind.virtualtable.model.VirtualTable;
import com.ontomind.virtualtable.repository.VirtualTableRepository;
import com.ontomind.virtualtable.service.VirtualTableService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 虚拟表服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VirtualTableServiceImpl implements VirtualTableService {

    private final VirtualTableRepository virtualTableRepository;

    @Override
    @Transactional
    public VirtualTable create(VirtualTable virtualTable) {
        log.info("创建虚拟表: {}", virtualTable.getName());
        return virtualTableRepository.save(virtualTable);
    }

    @Override
    public VirtualTable getById(String id) {
        return virtualTableRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("虚拟表不存在: " + id));
    }

    @Override
    public List<VirtualTable> list(String tenantId) {
        return virtualTableRepository.findByTenantId(tenantId);
    }

    @Override
    public Page<VirtualTable> listPaged(String tenantId, int page, int size) {
        List<VirtualTable> all = virtualTableRepository.findByTenantId(tenantId);
        // 手动分页（简化实现）
        int start = page * size;
        int end = Math.min(start + size, all.size());
        if (start > all.size()) {
            start = all.size();
        }
        List<VirtualTable> pageContent = all.subList(start, end);
        return new org.springframework.data.domain.PageImpl<>(
                pageContent,
                org.springframework.data.domain.PageRequest.of(page, size),
                all.size()
        );
    }

    @Override
    @Transactional
    public VirtualTable update(String id, VirtualTable virtualTable) {
        VirtualTable existing = getById(id);
        existing.setName(virtualTable.getName());
        existing.setSchemaJson(virtualTable.getSchemaJson());
        existing.setDatasourceId(virtualTable.getDatasourceId());
        return virtualTableRepository.save(existing);
    }

    @Override
    @Transactional
    public void delete(String id) {
        VirtualTable vt = getById(id);
        virtualTableRepository.delete(vt);
    }

    @Override
    public VirtualTable mapOntology(String id, String targetObjectType, String fieldMappingsJson, String linkMappingsJson) {
        VirtualTable vt = getById(id);
        // 简化实现：返回原始虚拟表
        log.info("映射虚拟表到本体: {}, targetObjectType={}", vt.getName(), targetObjectType);
        return vt;
    }

    @Override
    public Map<String, Object> queryData(String id, Map<String, Object> filter, int page, int size) {
        VirtualTable vt = getById(id);
        // 简化实现
        Map<String, Object> result = new HashMap<>();
        result.put("virtualTableId", vt.getId());
        result.put("name", vt.getName());
        result.put("filter", filter);
        result.put("page", page);
        result.put("size", size);
        result.put("message", "查询数据 - 简化实现");
        return result;
    }

    @Override
    public Map<String, Object> executeSqlQuery(String id, String sqlQuery, Map<String, Object> parameters) {
        VirtualTable vt = getById(id);
        // 简化实现
        Map<String, Object> result = new HashMap<>();
        result.put("virtualTableId", vt.getId());
        result.put("name", vt.getName());
        result.put("sqlQuery", sqlQuery);
        result.put("message", "SQL查询执行 - 简化实现");
        return result;
    }
}