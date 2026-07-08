package com.ontomind.connector.controller;

import com.ontomind.common.response.Result;
import com.ontomind.connector.model.DataSource;
import com.ontomind.connector.model.TableSchema;
import com.ontomind.connector.service.DataSourceService;
import com.ontomind.connector.service.DataSourceService.TableDataResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 数据源管理控制器
 */
@Tag(name = "数据源管理", description = "数据连接器注册与管理")
@RestController
@RequestMapping("/api/v1/datasources")
@RequiredArgsConstructor
public class DataSourceController {

    private final DataSourceService dataSourceService;

    @Operation(summary = "注册新数据源")
    @PostMapping
    public Result<DataSource> create(@Valid @RequestBody DataSource dataSource) {
        return Result.success(dataSourceService.create(dataSource));
    }

    @Operation(summary = "获取数据源列表")
    @GetMapping
    public Result<List<DataSource>> list(
            @RequestParam(defaultValue = "default") String tenantId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "20") int size) {
        Pageable pageable = Pageable.unpaged();
        if (page >= 0 && size > 0) {
            pageable = PageRequest.of(page, size);
        }
        Page<DataSource> dataPage = dataSourceService.list(tenantId, type, pageable);
        return Result.success(dataPage.getContent());
    }

    @Operation(summary = "获取数据源详情")
    @GetMapping("/{id}")
    public Result<DataSource> getById(@PathVariable String id) {
        return Result.success(dataSourceService.getById(id));
    }

    @Operation(summary = "更新数据源")
    @PutMapping("/{id}")
    public Result<DataSource> update(@PathVariable String id, @RequestBody DataSource dataSource) {
        return Result.success(dataSourceService.update(id, dataSource));
    }

    @Operation(summary = "删除数据源")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable String id) {
        dataSourceService.delete(id);
        return Result.success(null);
    }

    @Operation(summary = "测试数据源连接")
    @PostMapping("/{id}/test-connection")
    public Result<DataSourceService.ConnectionTestResult> testConnection(@PathVariable String id) {
        return Result.success(dataSourceService.testConnection(id));
    }

    @Operation(summary = "获取数据源中的表列表")
    @GetMapping("/{id}/tables")
    public Result<List<TableSchema>> listTables(@PathVariable String id) {
        return Result.success(dataSourceService.discoverTables(id));
    }

    @Operation(summary = "自动发现数据源中的所有表")
    @GetMapping("/{id}/discover-tables")
    public Result<List<TableSchema>> discoverTables(@PathVariable String id) {
        return Result.success(dataSourceService.discoverTables(id));
    }

    @Operation(summary = "获取指定表的详细 Schema")
    @GetMapping("/{id}/tables/{tableName}/schema")
    public Result<TableSchema> getTableSchema(
            @PathVariable String id,
            @PathVariable String tableName) {
        return Result.success(dataSourceService.getTableSchema(id, tableName));
    }

    @Operation(summary = "查询表数据")
    @GetMapping("/{id}/tables/{tableName}/data")
    public Result<TableDataResult> queryTableData(
            @PathVariable String id,
            @PathVariable String tableName,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.success(dataSourceService.queryTableData(id, tableName, page, size));
    }
}
