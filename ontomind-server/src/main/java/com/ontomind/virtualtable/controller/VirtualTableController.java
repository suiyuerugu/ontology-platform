package com.ontomind.virtualtable.controller;

import com.ontomind.common.response.Result;
import com.ontomind.virtualtable.model.VirtualTable;
import com.ontomind.virtualtable.service.VirtualTableService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 虚拟表管理控制器
 */
@Tag(name = "虚拟表管理", description = "虚拟表定义、查询、自动发现")
@RestController
@RequestMapping("/api/v1/virtual-tables")
@RequiredArgsConstructor
public class VirtualTableController {

    private final VirtualTableService virtualTableService;

    @Operation(summary = "创建虚拟表")
    @PostMapping
    public Result<VirtualTable> create(@Valid @RequestBody VirtualTable virtualTable) {
        return Result.success(virtualTableService.create(virtualTable));
    }

    @Operation(summary = "获取虚拟表列表")
    @GetMapping
    public Result<List<VirtualTable>> list(
            @RequestParam(defaultValue = "default") String tenantId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        Page<VirtualTable> result = virtualTableService.listPaged(tenantId, page, size);
        return Result.success(result.getContent());
    }

    @Operation(summary = "获取虚拟表详情")
    @GetMapping("/{id}")
    public Result<VirtualTable> getById(@PathVariable String id) {
        return Result.success(virtualTableService.getById(id));
    }

    @Operation(summary = "更新虚拟表")
    @PutMapping("/{id}")
    public Result<VirtualTable> update(@PathVariable String id, @RequestBody VirtualTable virtualTable) {
        return Result.success(virtualTableService.update(id, virtualTable));
    }

    @Operation(summary = "删除虚拟表")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable String id) {
        virtualTableService.delete(id);
        return Result.success(null);
    }

    @Operation(summary = "查询虚拟表数据")
    @PostMapping("/{id}/query")
    public Result<Map<String, Object>> query(
            @PathVariable String id,
            @RequestBody(required = false) Map<String, Object> filter,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Result.success(virtualTableService.queryData(id, filter, page, size));
    }

    @Operation(summary = "将虚拟表映射到本体对象")
    @PostMapping("/{id}/map-ontology")
    public Result<VirtualTable> mapOntology(
            @PathVariable String id,
            @RequestBody Map<String, Object> mapping) {
        String targetObjectType = (String) mapping.get("targetObjectType");
        String fieldMappings = mapping.get("fieldMappings").toString();
        String linkMappings = mapping.getOrDefault("linkMappings", "[]").toString();
        return Result.success(virtualTableService.mapOntology(id, targetObjectType, fieldMappings, linkMappings));
    }
}
