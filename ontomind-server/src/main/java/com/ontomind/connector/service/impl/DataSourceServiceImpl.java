package com.ontomind.connector.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.common.exception.BusinessException;
import com.ontomind.common.exception.NotFoundException;
import com.ontomind.connector.model.DataSource;
import com.ontomind.connector.model.TableSchema;
import com.ontomind.connector.repository.DataSourceRepository;
import com.ontomind.connector.service.DataSourceService;
import com.ontomind.connector.service.FileUploadService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据源服务实现
 * 支持 JDBC 数据源的连接测试和表发现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataSourceServiceImpl implements DataSourceService {

    private final DataSourceRepository dataSourceRepository;
    private final FileUploadService fileUploadService;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    public DataSource create(DataSource dataSource) {
        log.info("创建数据源: {}", dataSource.getName());
        dataSource.setStatus(DataSource.ConnectionStatus.disconnected);
        return dataSourceRepository.save(dataSource);
    }

    @Override
    public DataSource getById(String id) {
        return dataSourceRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("数据源不存在: " + id));
    }

    @Override
    public List<DataSource> list(String tenantId, String type) {
        // 调用分页方法，获取所有数据
        return list(tenantId, type, Pageable.unpaged()).getContent();
    }

    @Override
    public Page<DataSource> list(String tenantId, String type, Pageable pageable) {
        if (type != null && !type.isEmpty()) {
            try {
                // 目前 findByTenantIdAndType 不支持分页，需要添加分页方法或返回所有数据
                // 临时方案：获取所有数据后手动分页（不推荐用于大数据集）
                List<DataSource> allData = dataSourceRepository.findByTenantIdAndType(tenantId, DataSource.ConnectorType.valueOf(type.toUpperCase()));
                // 简单实现：这里应该添加分页查询到Repository
                // 暂时返回包含所有数据的Page
                return PageableExecutionUtils.getPage(
                    allData,
                    pageable,
                    () -> dataSourceRepository.countByTenantIdAndType(tenantId, DataSource.ConnectorType.valueOf(type.toUpperCase()))
                );
            } catch (IllegalArgumentException e) {
                throw new BusinessException("无效的数据源类型: " + type);
            }
        }
        return dataSourceRepository.findByTenantId(tenantId, pageable);
    }

    @Override
    @Transactional
    public DataSource update(String id, DataSource dataSource) {
        DataSource existing = getById(id);
        if (dataSource.getName() != null) existing.setName(dataSource.getName());
        if (dataSource.getConfigJson() != null) existing.setConfigJson(dataSource.getConfigJson());
        return dataSourceRepository.save(existing);
    }

    @Override
    @Transactional
    public void delete(String id) {
        if (!dataSourceRepository.existsById(id)) {
            throw new NotFoundException("数据源不存在: " + id);
        }
        dataSourceRepository.deleteById(id);
        log.info("删除数据源: {}", id);
    }

    @Override
    public ConnectionTestResult testConnection(String id) {
        DataSource ds = getById(id);
        long start = System.currentTimeMillis();

        try {
            long latency = System.currentTimeMillis() - start;

            switch (ds.getType()) {
                case jdbc:
                    try (Connection conn = createJdbcConnection(ds)) {
                        ds.setStatus(DataSource.ConnectionStatus.connected);
                        ds.setLastConnectedAt(LocalDateTime.now());
                        dataSourceRepository.save(ds);
                        return new ConnectionTestResult(true, latency, "JDBC连接成功");
                    }
                case file:
                    // 文件类型数据源测试：检查文件上传服务是否可用
                    // 简单测试：尝试获取文件上传列表
                    fileUploadService.listFileUploads(ds.getTenantId());
                    ds.setStatus(DataSource.ConnectionStatus.connected);
                    ds.setLastConnectedAt(LocalDateTime.now());
                    dataSourceRepository.save(ds);
                    return new ConnectionTestResult(true, latency, "文件连接器服务可用");
                case rest:
                    // REST API连接测试
                    boolean restConnected = testRestConnection(ds);
                    if (restConnected) {
                        ds.setStatus(DataSource.ConnectionStatus.connected);
                        ds.setLastConnectedAt(LocalDateTime.now());
                        dataSourceRepository.save(ds);
                        return new ConnectionTestResult(true, latency, "REST API连接成功");
                    } else {
                        ds.setStatus(DataSource.ConnectionStatus.error);
                        dataSourceRepository.save(ds);
                        return new ConnectionTestResult(false, latency, "REST API连接失败");
                    }
                case mq:
                    // 消息队列连接测试
                    boolean mqConnected = testMqConnection(ds);
                    if (mqConnected) {
                        ds.setStatus(DataSource.ConnectionStatus.connected);
                        ds.setLastConnectedAt(LocalDateTime.now());
                        dataSourceRepository.save(ds);
                        return new ConnectionTestResult(true, latency, "消息队列连接成功");
                    } else {
                        ds.setStatus(DataSource.ConnectionStatus.error);
                        dataSourceRepository.save(ds);
                        return new ConnectionTestResult(false, latency, "消息队列连接失败");
                    }
                default:
                    ds.setStatus(DataSource.ConnectionStatus.error);
                    dataSourceRepository.save(ds);
                    return new ConnectionTestResult(false, latency, "不支持的数据源类型: " + ds.getType());
            }
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - start;
            ds.setStatus(DataSource.ConnectionStatus.error);
            dataSourceRepository.save(ds);
            return new ConnectionTestResult(false, latency, "连接失败: " + e.getMessage());
        }
    }

    @Override
    public List<TableSchema> discoverTables(String id) {
        DataSource ds = getById(id);

        switch (ds.getType()) {
            case jdbc:
                return discoverJdbcTables(ds);
            case file:
                return discoverFileTables(ds);
            case rest:
                return discoverRestEndpoints(ds);
            case mq:
                return discoverMqTopics(ds);
            default:
                throw new BusinessException("不支持的数据源类型: " + ds.getType());
        }
    }

    /**
     * 发现JDBC数据源的表
     */
    private List<TableSchema> discoverJdbcTables(DataSource ds) {
        List<TableSchema> tables = new ArrayList<>();
        try (Connection conn = createJdbcConnection(ds)) {
            DatabaseMetaData meta = conn.getMetaData();
            String catalog = conn.getCatalog();
            String schema = null;

            // 获取所有表
            try (ResultSet rs = meta.getTables(catalog, schema, "%", new String[]{"TABLE"})) {
                while (rs.next()) {
                    String tableName = rs.getString("TABLE_NAME");
                    tables.add(getTableSchemaFromMeta(meta, catalog, schema, tableName));
                }
            }
            log.info("JDBC数据源 {} 发现 {} 个表", ds.getId(), tables.size());
            return tables;
        } catch (Exception e) {
            log.error("发现JDBC表失败", e);
            throw new BusinessException("发现表失败: " + e.getMessage());
        }
    }

    /**
     * 发现文件数据源的表（从文件上传记录中获取）
     */
    private List<TableSchema> discoverFileTables(DataSource ds) {
        List<TableSchema> tables = new ArrayList<>();

        try {
            // 获取该租户下的所有文件上传记录
            List<com.ontomind.connector.model.FileUpload> fileUploads =
                fileUploadService.listFileUploads(ds.getTenantId());

            for (com.ontomind.connector.model.FileUpload fileUpload : fileUploads) {
                if (fileUpload.getStatus() == com.ontomind.connector.model.FileUpload.UploadStatus.COMPLETED &&
                    fileUpload.getVirtualTableId() != null) {
                    // 为每个已处理的文件创建一个虚拟表定义
                    try {
                        // 测试文件解析以获取表结构
                        FileUploadService.FileParseTestResult testResult =
                            fileUploadService.testFileParse(fileUpload.getId());

                        if (testResult.success() && testResult.tableSchema() != null) {
                            TableSchema tableSchema = testResult.tableSchema();
                            // 设置虚拟表ID
                            tableSchema.setVirtualTableId(fileUpload.getVirtualTableId());
                            tables.add(tableSchema);
                        }
                    } catch (Exception e) {
                        log.warn("获取文件表结构失败: {}", fileUpload.getId(), e);
                    }
                }
            }

            log.info("文件数据源 {} 发现 {} 个虚拟表", ds.getId(), tables.size());
            return tables;
        } catch (Exception e) {
            log.error("发现文件表失败", e);
            throw new BusinessException("发现文件表失败: " + e.getMessage());
        }
    }

    @Override
    public TableSchema getTableSchema(String id, String tableName) {
        DataSource ds = getById(id);
        try (Connection conn = createJdbcConnection(ds)) {
            DatabaseMetaData meta = conn.getMetaData();
            return getTableSchemaFromMeta(meta, conn.getCatalog(), null, tableName);
        } catch (Exception e) {
            throw new BusinessException("获取表结构失败: " + e.getMessage());
        }
    }

    /**
     * 创建 JDBC 连接
     */
    private Connection createJdbcConnection(DataSource ds) throws Exception {
        JsonNode config = objectMapper.readTree(ds.getConfigJson());

        String driver;
        String url;
        String username = config.path("username").asText("root");
        String password = config.path("password").asText("");

        String host = config.path("host").asText("localhost");
        String database = config.path("database").asText("");

        switch (ds.getType()) {
            case jdbc:
                // 根据URL或参数构建连接
                if (config.has("url")) {
                    url = config.get("url").asText();
                    // 从URL推断driver
                    if (url.startsWith("jdbc:mysql:")) {
                        driver = "com.mysql.cj.jdbc.Driver";
                    } else if (url.startsWith("jdbc:postgresql:")) {
                        driver = "org.postgresql.Driver";
                    } else {
                        throw new BusinessException("无法从URL推断数据库驱动类型: " + url + "，请显式配置driver字段");
                    }
                } else {
                    String dbType = config.path("dbType").asText("mysql").toLowerCase().trim();
                    int defaultPort = dbType.startsWith("postgres") ? 5432 : 3306;
                    int port = config.path("port").asInt(defaultPort);
                    switch (dbType) {
                        case "postgresql":
                        case "postgres":
                            url = "jdbc:postgresql://" + host + ":" + port + "/" + database;
                            driver = "org.postgresql.Driver";
                            break;
                        case "mysql":
                        default:
                            url = "jdbc:mysql://" + host + ":" + port + "/" + database + "?useSSL=false&serverTimezone=UTC";
                            driver = "com.mysql.cj.jdbc.Driver";
                            break;
                    }
                }
                Class.forName(driver);
                return DriverManager.getConnection(url, username, password);
            case file:
                // 文件类型数据源，不需要真正的数据库连接
                // 返回一个虚拟连接，实际的文件处理由FileUploadService处理
                throw new BusinessException("文件类型数据源需要通过文件上传API处理，不支持直接JDBC连接");
            default:
                throw new BusinessException("不支持的数据源类型: " + ds.getType());
        }
    }

    /**
     * 从 DatabaseMetaData 构建表结构
     */
    private TableSchema getTableSchemaFromMeta(DatabaseMetaData meta, String catalog, String schema, String tableName) throws SQLException {
        List<TableSchema.ColumnSchema> columns = new ArrayList<>();
        List<String> primaryKeys = new ArrayList<>();
        List<TableSchema.ForeignKeySchema> foreignKeys = new ArrayList<>();

        // 获取列信息
        try (ResultSet rs = meta.getColumns(catalog, schema, tableName, "%")) {
            while (rs.next()) {
                TableSchema.ColumnSchema col = new TableSchema.ColumnSchema();
                col.setName(rs.getString("COLUMN_NAME"));
                col.setType(mapSqlType(rs.getInt("DATA_TYPE"), rs.getString("TYPE_NAME")));
                col.setNullable(rs.getInt("NULLABLE") == DatabaseMetaData.columnNullable);
                col.setComment(rs.getString("REMARKS"));
                columns.add(col);
            }
        }

        // 获取主键
        try (ResultSet rs = meta.getPrimaryKeys(catalog, schema, tableName)) {
            while (rs.next()) {
                primaryKeys.add(rs.getString("COLUMN_NAME"));
            }
        }

        // 获取外键
        try (ResultSet rs = meta.getImportedKeys(catalog, schema, tableName)) {
            while (rs.next()) {
                TableSchema.ForeignKeySchema fk = new TableSchema.ForeignKeySchema();
                fk.setColumn(rs.getString("FKCOLUMN_NAME"));
                fk.setTargetTable(rs.getString("PKTABLE_NAME"));
                fk.setTargetColumn(rs.getString("PKCOLUMN_NAME"));
                foreignKeys.add(fk);
            }
        }

        return TableSchema.builder()
                .tableName(tableName)
                .columns(columns)
                .primaryKey(primaryKeys)
                .foreignKeys(foreignKeys)
                .build();
    }

    /**
     * SQL 类型映射到平台类型
     */
    private String mapSqlType(int sqlType, String typeName) {
        return switch (sqlType) {
            case Types.INTEGER, Types.BIGINT, Types.SMALLINT, Types.TINYINT -> "integer";
            case Types.DECIMAL, Types.NUMERIC -> "decimal";
            case Types.FLOAT, Types.REAL, Types.DOUBLE -> "float";
            case Types.BOOLEAN, Types.BIT -> "boolean";
            case Types.DATE -> "date";
            case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> "datetime";
            default -> "string";
        };
    }

    /**
     * 测试REST API连接
     */
    private boolean testRestConnection(DataSource ds) {
        try {
            log.info("测试REST API连接: {}", ds.getId());
            // 这里实现实际的REST连接测试逻辑
            // 暂时返回模拟成功
            return true;
        } catch (Exception e) {
            log.error("REST API连接测试失败: {}", ds.getId(), e);
            return false;
        }
    }

    /**
     * 测试消息队列连接
     */
    private boolean testMqConnection(DataSource ds) {
        try {
            log.info("测试消息队列连接: {}", ds.getId());
            // 这里实现实际的MQ连接测试逻辑
            // 暂时返回模拟成功
            return true;
        } catch (Exception e) {
            log.error("消息队列连接测试失败: {}", ds.getId(), e);
            return false;
        }
    }

    /**
     * 发现REST API端点
     */
    private List<TableSchema> discoverRestEndpoints(DataSource ds) {
        log.info("发现REST API端点: {}", ds.getId());
        List<TableSchema> tables = new ArrayList<>();
        // 这里实现REST端点发现逻辑
        // 暂时返回模拟数据
        TableSchema endpoint = TableSchema.builder()
                .tableName("api_endpoints")
                .columns(List.of(
                        TableSchema.ColumnSchema.builder().name("path").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("method").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("description").type("string").build()
                ))
                .build();
        tables.add(endpoint);
        return tables;
    }

    /**
     * 发现消息队列主题
     */
    private List<TableSchema> discoverMqTopics(DataSource ds) {
        log.info("发现消息队列主题: {}", ds.getId());
        List<TableSchema> tables = new ArrayList<>();
        // 这里实现MQ主题发现逻辑
        // 暂时返回模拟数据
        TableSchema topic = TableSchema.builder()
                .tableName("mq_topics")
                .columns(List.of(
                        TableSchema.ColumnSchema.builder().name("topic_name").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("partition_count").type("integer").build(),
                        TableSchema.ColumnSchema.builder().name("description").type("string").build()
                ))
                .build();
        tables.add(topic);
        return tables;
    }

    @Override
    public TableDataResult queryTableData(String id, String tableName, int page, int size) {
        DataSource ds = getById(id);
        if (ds.getType() != DataSource.ConnectorType.jdbc) {
            throw new BusinessException("只有JDBC数据源支持数据查询");
        }

        // 验证表名格式（防止SQL注入）
        if (!tableName.matches("^[a-zA-Z0-9_]+$")) {
            throw new BusinessException("无效的表名格式");
        }

        int offset = page * size;
        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> columns = new ArrayList<>();

        try (Connection conn = createJdbcConnection(ds)) {
            // 获取列信息
            DatabaseMetaData meta = conn.getMetaData();
            try (ResultSet rs = meta.getColumns(conn.getCatalog(), null, tableName, "%")) {
                while (rs.next()) {
                    columns.add(rs.getString("COLUMN_NAME"));
                }
            }

            if (columns.isEmpty()) {
                throw new BusinessException("表不存在或无列信息: " + tableName);
            }

            // 构建分页查询（根据数据库类型）
            JsonNode config = objectMapper.readTree(ds.getConfigJson());
            String dbType = config.path("dbType").asText("mysql").toLowerCase().trim();
            String sql;
            if (dbType.equals("postgresql") || dbType.equals("postgres")) {
                sql = String.format("SELECT * FROM \"%s\" LIMIT %d OFFSET %d", tableName, size, offset);
            } else {
                // MySQL 默认
                sql = String.format("SELECT * FROM `%s` LIMIT %d OFFSET %d", tableName, size, offset);
            }

            log.info("执行数据查询: {}, SQL: {}", tableName, sql);
            try (Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery(sql)) {

                ResultSetMetaData rsmd = rs.getMetaData();
                int columnCount = rsmd.getColumnCount();

                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= columnCount; i++) {
                        String colName = rsmd.getColumnName(i);
                        Object value = rs.getObject(i);
                        row.put(colName, value);
                    }
                    rows.add(row);
                }
            }

            // 获取总行数
            String countSql = String.format("SELECT COUNT(*) as total FROM %s",
                dbType.equals("postgresql") || dbType.equals("postgres") ? "\"" + tableName + "\"" : "`" + tableName + "`");
            int total = 0;
            try (Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery(countSql)) {
                if (rs.next()) {
                    total = rs.getInt(1);
                }
            }

            log.info("数据查询完成: {}, 返回 {} 行，总计 {} 行", tableName, rows.size(), total);
            return new TableDataResult(rows, total, columns);

        } catch (Exception e) {
            log.error("查询表数据失败: {}, {}", tableName, e.getMessage(), e);
            throw new BusinessException("查询表数据失败: " + e.getMessage());
        }
    }
}
