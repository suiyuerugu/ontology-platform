package com.ontomind.instantiation.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.common.exception.BusinessException;
import com.ontomind.common.exception.NotFoundException;
import com.ontomind.connector.model.DataSource;
import com.ontomind.connector.model.TableSchema;
import com.ontomind.connector.service.DataSourceService;
import com.ontomind.instantiation.model.*;
import com.ontomind.instantiation.repository.InstantiationTaskRepository;
import com.ontomind.instantiation.service.InstantiationService;
import com.ontomind.modelconfig.model.ModelConfig;
import com.ontomind.modelconfig.model.ModelProvider;
import com.ontomind.modelconfig.service.ModelConfigService;
import com.ontomind.ontology.model.LinkType;
import com.ontomind.ontology.model.ObjectType;
import com.ontomind.ontology.model.Ontology;
import com.ontomind.ontology.service.OntologyService;
import com.ontomind.ontology.service.reasoning.ReasoningService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.rdf.model.*;
import org.apache.jena.vocabulary.OWL;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.apache.jena.vocabulary.XSD;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 本体实例化服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InstantiationServiceImpl implements InstantiationService {

    private final InstantiationTaskRepository taskRepository;
    private final DataSourceService dataSourceService;
    private final OntologyService ontologyService;
    private final ReasoningService reasoningService;
    private final ModelConfigService modelConfigService;
    private final ObjectMapper objectMapper;

    /** 共享 HttpClient 实例，复用连接池 */
    private static final java.net.http.HttpClient SHARED_HTTP_CLIENT = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(30))
            .version(java.net.http.HttpClient.Version.HTTP_1_1)  // 使用 HTTP/1.1 避免大请求的兼容性问题
            .build();

    /** 共享 RestTemplate 实例，复用连接池 */
    private static final org.springframework.web.client.RestTemplate SHARED_REST_TEMPLATE = new org.springframework.web.client.RestTemplate();

    /** 专用异步线程池，避免占用 ForkJoinPool.commonPool */
    private static final java.util.concurrent.ExecutorService ASYNC_EXECUTOR = java.util.concurrent.Executors.newFixedThreadPool(
            Math.max(4, Runtime.getRuntime().availableProcessors()),
            r -> { Thread t = new Thread(r); t.setName("inst-async-" + Thread.currentThread().getId()); t.setDaemon(true); return t; }
    );

    @Value("${agent.service-url:http://localhost:8000}")
    private String agentServiceUrl;

    // ==================== 任务管理 ====================

    @Override
    @Transactional
    public InstantiationTask createTask(InstantiationTask task) {
        log.info("创建实例化任务: {}", task.getName());
        // 如果没有指定版本号，自动计算下一个版本号
        if (task.getVersion() == null || task.getVersion().isEmpty()) {
            task.setVersion(getNextVersion(task.getOntologyId()));
        }
        // 自动设置Jena命名图名称: inst_{ontologyId}_v{version}
        task.setJenaModelName("inst_" + task.getOntologyId() + "_v" + task.getVersion());
        return taskRepository.save(task);
    }

    @Override
    public String getNextVersion(String ontologyId) {
        long count = taskRepository.countByOntologyIdAndStatus(ontologyId, InstantiationTask.TaskStatus.COMPLETED);
        return "1." + count + ".0";
    }

    @Override
    public List<InstantiationTask> listCompletedVersions(String ontologyId) {
        return taskRepository.findByOntologyIdAndStatusOrderByVersionDesc(ontologyId, InstantiationTask.TaskStatus.COMPLETED);
    }

    @Override
    public InstantiationTask getTask(String id) {
        return taskRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("实例化任务不存在: " + id));
    }

    @Override
    public List<InstantiationTask> listTasks(String tenantId) {
        return taskRepository.findByTenantId(tenantId);
    }

    @Override
    @Transactional
    public InstantiationTask updateTask(String id, InstantiationTask task) {
        InstantiationTask existing = getTask(id);
        if (task.getName() != null) existing.setName(task.getName());
        if (task.getDescription() != null) existing.setDescription(task.getDescription());
        if (task.getTableClassMapping() != null) existing.setTableClassMapping(task.getTableClassMapping());
        if (task.getFieldPropertyMapping() != null) existing.setFieldPropertyMapping(task.getFieldPropertyMapping());
        if (task.getReasoningConfig() != null) existing.setReasoningConfig(task.getReasoningConfig());
        if (task.getPreviewInfo() != null) existing.setPreviewInfo(task.getPreviewInfo());
        if (task.getResultInfo() != null) existing.setResultInfo(task.getResultInfo());
        if (task.getErrorLog() != null) existing.setErrorLog(task.getErrorLog());
        if (task.getStatus() != null) existing.setStatus(task.getStatus());
        if (task.getCurrentStep() != null) existing.setCurrentStep(task.getCurrentStep());
        return taskRepository.save(existing);
    }

    @Override
    @Transactional
    public void deleteTask(String id) {
        InstantiationTask task = getTask(id);
        // 同步删除Jena中的命名图
        if (task.getJenaModelName() != null && !task.getJenaModelName().isEmpty()) {
            try {
                Dataset dataset = getTdb2Dataset();
                dataset.begin(ReadWrite.WRITE);
                try {
                    if (dataset.containsNamedModel(task.getJenaModelName())) {
                        dataset.removeNamedModel(task.getJenaModelName());
                        log.info("已删除实例化版本 {} 对应的Jena命名图: {}", task.getVersion(), task.getJenaModelName());
                    }
                    dataset.commit();
                } catch (Exception e) {
                    dataset.abort();
                    log.warn("删除Jena命名图失败: {}", e.getMessage());
                } finally {
                    dataset.end();
                }
            } catch (Exception e) {
                log.warn("获取TDB2 Dataset失败，跳过Jena清理: {}", e.getMessage());
            }
        }
        // 同时清理可能残留的旧命名图格式（兼容已有数据）
        String legacyModelName = "inst_" + task.getId();
        try {
            Dataset dataset = getTdb2Dataset();
            dataset.begin(ReadWrite.WRITE);
            try {
                if (dataset.containsNamedModel(legacyModelName)) {
                    dataset.removeNamedModel(legacyModelName);
                    log.info("已清理旧格式Jena命名图: {}", legacyModelName);
                }
                String tempModelName = legacyModelName + "_temp";
                if (dataset.containsNamedModel(tempModelName)) {
                    dataset.removeNamedModel(tempModelName);
                    log.info("已清理旧格式临时Jena命名图: {}", tempModelName);
                }
                dataset.commit();
            } catch (Exception e) {
                dataset.abort();
            } finally {
                dataset.end();
            }
        } catch (Exception e) {
            log.warn("清理旧格式命名图失败: {}", e.getMessage());
        }
        taskRepository.delete(task);
    }

    // ==================== 第一步：数据源选择 ====================

    @Override
    public Map<String, Object> getDataSourceInfo(String datasourceId) {
        DataSource ds = dataSourceService.getById(datasourceId);
        List<TableSchema> tables = dataSourceService.discoverTables(datasourceId);

        List<Map<String, Object>> tableList = tables.stream().map(t -> {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("tableName", t.getTableName());
            map.put("columns", t.getColumns() != null
                    ? t.getColumns().stream().map(c -> {
                        Map<String, Object> col = new LinkedHashMap<>();
                        col.put("name", c.getName());
                        col.put("type", c.getType());
                        col.put("nullable", c.isNullable());
                        col.put("comment", c.getComment());
                        return col;
                    }).collect(Collectors.toList())
                    : List.of());
            map.put("primaryKey", t.getPrimaryKey());
            map.put("foreignKeys", t.getForeignKeys());
            return map;
        }).collect(Collectors.toList());

        // 异步获取各表行数（不阻塞前端加载）
        final Map<String, Long> tableRowCounts = new java.util.concurrent.ConcurrentHashMap<>();
        ASYNC_EXECUTOR.submit(() -> {
            try (Connection conn = createJdbcConnection(ds)) {
                for (TableSchema table : tables) {
                    try {
                        String countSql = "SELECT COUNT(*) FROM " + quoteIdentifier(table.getTableName());
                        try (java.sql.Statement stmt = conn.createStatement();
                             ResultSet rs = stmt.executeQuery(countSql)) {
                            if (rs.next()) {
                                tableRowCounts.put(table.getTableName(), rs.getLong(1));
                            }
                        }
                    } catch (SQLException e) {
                        log.warn("获取表 {} 行数失败: {}", table.getTableName(), e.getMessage());
                        tableRowCounts.put(table.getTableName(), -1L);
                    }
                }
            } catch (SQLException e) {
                log.warn("获取表行数时连接失败: {}", e.getMessage());
            }
        });

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("datasource", Map.of(
                "id", ds.getId(),
                "name", ds.getName(),
                "type", ds.getType().name(),
                "status", ds.getStatus().name()
        ));
        result.put("tables", tableList);
        result.put("tableRowCounts", tableRowCounts);
        return result;
    }

    @Override
    public List<Map<String, String>> suggestTableClassMapping(String datasourceId, String ontologyId) {
        DataSource ds = dataSourceService.getById(datasourceId);
        List<TableSchema> tables = dataSourceService.discoverTables(datasourceId);
        List<ObjectType> objectTypes = ontologyService.findObjectTypes(ontologyId);

        // 构建表信息摘要
        StringBuilder tableInfo = new StringBuilder("## 数据库表结构\n\n");
        for (TableSchema table : tables) {
            tableInfo.append("### 表: ").append(table.getTableName()).append("\n");
            if (table.getColumns() != null) {
                for (TableSchema.ColumnSchema col : table.getColumns()) {
                    tableInfo.append("- ").append(col.getName()).append(" (").append(col.getType()).append(")");
                    if (col.getComment() != null && !col.getComment().isEmpty()) {
                        tableInfo.append(": ").append(col.getComment());
                    }
                    tableInfo.append("\n");
                }
            }
            tableInfo.append("\n");
        }

        // 构建本体类信息
        StringBuilder classInfo = new StringBuilder("## 本体模型类定义\n\n");
        for (ObjectType ot : objectTypes) {
            classInfo.append("- IRI: ").append(ot.getIri());
            classInfo.append(", Label: ").append(ot.getLabel());
            if (ot.getDescription() != null) {
                classInfo.append(", 描述: ").append(ot.getDescription());
            }
            if (ot.getPropertiesJson() != null) {
                classInfo.append(", 数据属性: ").append(ot.getPropertiesJson());
            }
            classInfo.append("\n");
        }

        // 调用大模型进行语义匹配
        String prompt = formatTableClassMappingPrompt(tableInfo.toString(), classInfo.toString());
        String llmResponse = callLlm(prompt);

        try {
            return parseTableClassMappingResponse(llmResponse);
        } catch (Exception e) {
            log.warn("解析大模型表→类映射结果失败，使用默认映射: {}", e.getMessage());
            // 降级：按名称相似度简单匹配
            return fallbackTableClassMapping(tables, objectTypes);
        }
    }

    @Override
    @Transactional
    public InstantiationTask saveTableClassMapping(String taskId, List<Map<String, String>> mappings) {
        InstantiationTask task = getTask(taskId);
        try {
            task.setTableClassMapping(objectMapper.writeValueAsString(mappings));
            task.setCurrentStep(InstantiationTask.TaskStep.DATA_MAPPING);
            task.setStatus(InstantiationTask.TaskStatus.MAPPING);
            return taskRepository.save(task);
        } catch (JsonProcessingException e) {
            throw new BusinessException("保存表→类映射失败: " + e.getMessage());
        }
    }

    // ==================== 第二步：数据映射配置 ====================

    @Override
    public List<MappingSuggestion> suggestFieldPropertyMapping(String taskId) {
        InstantiationTask task = getTask(taskId);
        if (task.getTableClassMapping() == null) {
            throw new BusinessException("请先完成表→类映射配置");
        }

        try {
            List<Map<String, String>> tableClassMappings =
                    objectMapper.readValue(task.getTableClassMapping(), new TypeReference<>() {});

            DataSource ds = dataSourceService.getById(task.getDatasourceId());
            List<ObjectType> objectTypes = ontologyService.findObjectTypes(task.getOntologyId());

            List<MappingSuggestion> suggestions = new ArrayList<>();

            for (Map<String, String> mapping : tableClassMappings) {
                String tableName = mapping.get("tableName");
                String classIri = mapping.get("classIri");
                String classLabel = mapping.get("classLabel");

                // 获取表的字段信息
                TableSchema tableSchema = dataSourceService.getTableSchema(ds.getId(), tableName);

                // 找到对应的 ObjectType
                ObjectType objectType = objectTypes.stream()
                        .filter(ot -> classIri.equals(ot.getIri()))
                        .findFirst()
                        .orElse(null);

                // 构建LLM提示词
                String prompt = buildFieldMappingPrompt(tableName, tableSchema, objectType, objectTypes);
                String llmResponse = callLlm(prompt);

                try {
                    List<MappingSuggestion.FieldMapping> fieldMappings =
                            parseFieldMappingResponse(llmResponse, classIri, classLabel);
                    suggestions.add(MappingSuggestion.builder()
                            .tableName(tableName)
                            .classIri(classIri)
                            .classLabel(classLabel)
                            .mappings(fieldMappings)
                            .build());
                } catch (Exception e) {
                    log.warn("解析表 {} 字段映射失败，使用简单匹配: {}", tableName, e.getMessage());
                    // 降级：简单按名称匹配
                    List<MappingSuggestion.FieldMapping> fallbackMappings =
                            fallbackFieldMapping(tableSchema, objectType, classIri, classLabel);
                    suggestions.add(MappingSuggestion.builder()
                            .tableName(tableName)
                            .classIri(classIri)
                            .classLabel(classLabel)
                            .mappings(fallbackMappings)
                            .build());
                }
            }

            return suggestions;
        } catch (JsonProcessingException e) {
            throw new BusinessException("解析表→类映射失败: " + e.getMessage());
        }
    }

    @Override
    @Transactional
    public InstantiationTask saveFieldPropertyMapping(String taskId, List<MappingSuggestion> suggestions) {
        InstantiationTask task = getTask(taskId);
        try {
            task.setFieldPropertyMapping(objectMapper.writeValueAsString(suggestions));
            task.setStatus(InstantiationTask.TaskStatus.MAPPING);
            return taskRepository.save(task);
        } catch (JsonProcessingException e) {
            throw new BusinessException("保存字段映射失败: " + e.getMessage());
        }
    }

    @Override
    public List<MappingSuggestion> loadFieldPropertyMapping(String taskId) {
        InstantiationTask task = getTask(taskId);
        if (task.getFieldPropertyMapping() == null) {
            return List.of();
        }
        try {
            return objectMapper.readValue(task.getFieldPropertyMapping(), new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new BusinessException("加载映射配置失败: " + e.getMessage());
        }
    }

    // ==================== 第三步：数据加载 ====================

    @Override
    public LoadPreview previewLoad(String taskId) {
        InstantiationTask task = getTask(taskId);
        DataSource ds = dataSourceService.getById(task.getDatasourceId());
        Ontology ontology = ontologyService.findById(task.getOntologyId());

        // 解析TTL文件，提取Schema三元组数、个体数、总三元组数
        long schemaTriples = 0;
        long ttlTotalTriples = 0;
        int ttlIndividuals = 0;
        int swrlRuleCount = 0;
        boolean swrlRulesComplete = false;
        boolean schemaLoaded = false;
        try {
            String ttlContent = getTtlContent(ontology);
            if (ttlContent != null && !ttlContent.isBlank()) {
                Dataset dataset = getTdb2Dataset();
                dataset.begin(ReadWrite.WRITE);
                try {
                    Model tempSchema = dataset.getNamedModel("_preview_schema_" + taskId);

                    // 尝试解析TTL，如果SWRL规则语法错误则跳过SWRL部分重试
                    boolean parsed = parseTtlToModel(ttlContent, tempSchema);
                    if (!parsed) {
                        // 去除SWRL规则部分后重试
                        String cleanedContent = removeSwrlRules(ttlContent);
                        if (cleanedContent != null && !cleanedContent.isBlank()) {
                            parsed = parseTtlToModel(cleanedContent, tempSchema);
                            if (parsed) {
                                log.info("预览: 已跳过SWRL规则部分，成功解析剩余内容");
                            }
                        }
                    }

                    if (parsed) {
                        ttlTotalTriples = tempSchema.size();

                        // 统计本体个体数和个体相关三元组
                        final String owlNamedIndividual = "http://www.w3.org/2002/07/owl#NamedIndividual";
                        try (org.apache.jena.query.QueryExecution qe = org.apache.jena.query.QueryExecutionFactory.create(
                                "SELECT (COUNT(DISTINCT ?s) AS ?indCount) (COUNT(?p) AS ?indTriples) WHERE { ?s a <" + owlNamedIndividual + "> . ?s ?p ?o }",
                                tempSchema)) {
                            org.apache.jena.query.ResultSet rs = qe.execSelect();
                            if (rs.hasNext()) {
                                org.apache.jena.query.QuerySolution sol = rs.next();
                                ttlIndividuals = sol.getLiteral("indCount").getInt();
                                long individualTriples = sol.getLiteral("indTriples").getLong();
                                // Schema三元组 = 总三元组 - 个体相关三元组
                                schemaTriples = ttlTotalTriples - individualTriples;
                            } else {
                                schemaTriples = ttlTotalTriples;
                            }
                        }

                        // 统计SWRL规则数及详细内容
                        try (org.apache.jena.query.QueryExecution qe = org.apache.jena.query.QueryExecutionFactory.create(
                                "SELECT (COUNT(DISTINCT ?rule) AS ?ruleCount) WHERE { ?rule a <http://www.w3.org/2003/11/swrl#Imp> }",
                                tempSchema)) {
                            org.apache.jena.query.ResultSet rs = qe.execSelect();
                            if (rs.hasNext()) {
                                swrlRuleCount = rs.next().getLiteral("ruleCount").getInt();
                            }
                        }
                        // 诊断：打印每个SWRL规则的详细三元组
                        if (swrlRuleCount > 0) {
                            try (org.apache.jena.query.QueryExecution qe = org.apache.jena.query.QueryExecutionFactory.create(
                                    "SELECT ?rule ?p ?o WHERE { ?rule a <http://www.w3.org/2003/11/swrl#Imp> . ?rule ?p ?o }",
                                    tempSchema)) {
                                org.apache.jena.query.ResultSet rs = qe.execSelect();
                                log.info("预览: SWRL规则详细内容:");
                                while (rs.hasNext()) {
                                    org.apache.jena.query.QuerySolution sol = rs.next();
                                    log.info("  rule={}, predicate={}, object={}", sol.getResource("rule"), sol.getResource("p"), sol.get("o"));
                                }
                            }
                            // 验证每个规则是否有body和head
                            try (org.apache.jena.query.QueryExecution qe = org.apache.jena.query.QueryExecutionFactory.create(
                                    "SELECT ?rule (BOUND(?body) AS ?hasBody) (BOUND(?head) AS ?hasHead) WHERE { ?rule a <http://www.w3.org/2003/11/swrl#Imp> . OPTIONAL { ?rule <http://www.w3.org/2003/11/swrl#body> ?body } . OPTIONAL { ?rule <http://www.w3.org/2003/11/swrl#head> ?head } }",
                                    tempSchema)) {
                                org.apache.jena.query.ResultSet rs = qe.execSelect();
                                java.util.List<String> incompleteRules = new java.util.ArrayList<>();
                                while (rs.hasNext()) {
                                    org.apache.jena.query.QuerySolution sol = rs.next();
                                    boolean hasBody = sol.getLiteral("hasBody").getBoolean();
                                    boolean hasHead = sol.getLiteral("hasHead").getBoolean();
                                    if (!hasBody || !hasHead) {
                                        incompleteRules.add(sol.getResource("rule").getURI() + " (body=" + hasBody + ", head=" + hasHead + ")");
                                    }
                                }
                                if (!incompleteRules.isEmpty()) {
                                    log.warn("预览: 以下SWRL规则缺少body或head: {}", String.join("; ", incompleteRules));
                                    swrlRulesComplete = false;
                                } else {
                                    log.info("预览: 所有SWRL规则均包含body和head");
                                    swrlRulesComplete = true;
                                }
                            }
                        } else {
                            log.warn("预览: SWRL规则数为0，TTL文件中的SWRL规则可能未能正确解析");
                            swrlRulesComplete = false;
                            // 尝试检查修复后的TTL内容是否包含swrl:Imp
                            String fixedTtl = fixSwrlTurtleSyntax(ttlContent);
                            if (fixedTtl.contains("swrl:Imp")) {
                                log.warn("预览: 修复后的TTL文本中包含swrl:Imp但解析后模型中无规则，可能是修复后的Turtle语法仍有问题");
                            }
                        }

                        schemaLoaded = true;
                        log.info("预览: TTL文件包含 {} 个三元组, {} 个本体个体, {} 条SWRL规则", ttlTotalTriples, ttlIndividuals, swrlRuleCount);
                    }

                    dataset.removeNamedModel("_preview_schema_" + taskId);
                    dataset.commit();
                } catch (Exception e) {
                    dataset.abort();
                    log.warn("预览: 解析TTL Schema失败: {}", e.getMessage());
                } finally {
                    dataset.end();
                }
            } else {
                log.warn("预览: TTL文件内容为空");
            }
        } catch (Exception e) {
            log.warn("预览: 读取TTL文件异常: {}", e.getMessage());
        }

        try {
            List<Map<String, String>> tableClassMappings =
                    objectMapper.readValue(task.getTableClassMapping(), new TypeReference<>() {});
            List<MappingSuggestion> fieldMappings =
                    task.getFieldPropertyMapping() != null
                            ? objectMapper.readValue(task.getFieldPropertyMapping(), new TypeReference<>() {})
                            : List.of();

            List<LoadPreview.TableStats> stats = new ArrayList<>();
            long totalRows = 0;
            int totalFieldMappings = 0;
            int estimatedIndividuals = 0;

            try (Connection conn = createJdbcConnection(ds)) {
                for (Map<String, String> tcm : tableClassMappings) {
                    String tableName = tcm.get("tableName");
                    String classLabel = tcm.getOrDefault("classLabel", tableName);

                    long rowCount = getRowCount(conn, tableName, ds);
                    totalRows += rowCount;

                    // 找到此表的字段映射数
                    int fmCount = fieldMappings.stream()
                            .filter(fm -> fm.getTableName().equals(tableName))
                            .mapToInt(fm -> fm.getMappings() != null ? fm.getMappings().size() : 0)
                            .sum();
                    totalFieldMappings += fmCount;

                    estimatedIndividuals += rowCount;

                    stats.add(LoadPreview.TableStats.builder()
                            .tableName(tableName)
                            .classLabel(classLabel)
                            .totalRows(rowCount)
                            .fieldMappings(fmCount)
                            .build());
                }
            }

            // 预计三元组 = TTL总三元组 + 数据库映射生成的增量三元组
            // 数据库每个行映射为一个个体，每行约有 (平均字段映射数) 个数据属性三元组 + 1个类型三元组
            long dbDataTriples = 0;
            if (totalRows > 0 && !tableClassMappings.isEmpty()) {
                int avgFieldsPerRow = totalFieldMappings / Math.max(1, tableClassMappings.size());
                dbDataTriples = totalRows * (1 + avgFieldsPerRow);
            }
            long estimatedTriples = ttlTotalTriples + dbDataTriples;
            // 预估数据量: 每个三元组约 200 字节
            String estimatedDataSize = formatSize(estimatedTriples * 200L);
            // 预估耗时: 简单估算，1000行/秒
            int estimatedDuration = (int) (totalRows / 1000) + 5;

            LoadPreview preview = LoadPreview.builder()
                    .tableStats(stats)
                    .schemaTriples(schemaTriples)
                    .ttlTotalTriples(ttlTotalTriples)
                    .ttlIndividuals(ttlIndividuals)
                    .swrlRuleCount(swrlRuleCount)
                    .swrlRulesComplete(swrlRulesComplete)
                    .schemaLoaded(schemaLoaded)
                    .estimatedIndividuals(ttlIndividuals + (int) totalRows)
                    .estimatedTriples(estimatedTriples)
                    .estimatedDataSize(estimatedDataSize)
                    .estimatedDurationSeconds(estimatedDuration)
                    .build();

            // 保存预览信息
            task.setPreviewInfo(objectMapper.writeValueAsString(preview));
            task.setStatus(InstantiationTask.TaskStatus.PREVIEWING);
            taskRepository.save(task);

            return preview;
        } catch (Exception e) {
            log.error("加载预览失败", e);
            throw new BusinessException("加载预览失败: " + e.getMessage());
        }
    }

    @Override
    @Transactional
    public LoadResult executeLoad(String taskId, InstantiationTask.LoadMode loadModeParam) {
        InstantiationTask task = getTask(taskId);
        DataSource ds = dataSourceService.getById(task.getDatasourceId());
        Ontology ontology = ontologyService.findById(task.getOntologyId());

        // 确定加载模式：优先使用传入参数，否则使用任务配置
        InstantiationTask.LoadMode loadMode = loadModeParam != null ? loadModeParam : task.getLoadMode();
        if (loadMode == null) loadMode = InstantiationTask.LoadMode.OVERWRITE;

        task.setStatus(InstantiationTask.TaskStatus.LOADING);
        task.setStartedAt(LocalDateTime.now());
        task.setLoadMode(loadMode);
        taskRepository.save(task);

        long startTime = System.currentTimeMillis();
        List<LoadResult.LoadError> errors = new ArrayList<>();
        int loadedRows = 0;
        int generatedIndividuals = 0;
        long generatedTriples = 0;
        int skippedRows = 0;
        // TTL加载统计
        int ttlIndividuals = 0;
        int classCount = 0;
        int swrlRuleCount = 0;

        try {
            List<Map<String, String>> tableClassMappings =
                    objectMapper.readValue(task.getTableClassMapping(), new TypeReference<>() {});
            List<MappingSuggestion> fieldMappings =
                    task.getFieldPropertyMapping() != null
                            ? objectMapper.readValue(task.getFieldPropertyMapping(), new TypeReference<>() {})
                            : List.of();

            // 获取TTL文件中的前缀定义
            String ttlContent = getTtlContent(ontology);
            Map<String, String> prefixes = extractPrefixes(ttlContent);

            // 使用版本化命名图策略
            // jenaModelName 格式: inst_{ontologyId}_v{version}
            String modelName = task.getJenaModelName();
            if (modelName == null || modelName.isEmpty()) {
                modelName = "inst_" + task.getOntologyId() + "_v" + task.getVersion();
                task.setJenaModelName(modelName);
                taskRepository.save(task);
            }
            String tempModelName = modelName + "_temp";

            // 先将 TTL 本体模型(Schema/TBox)加载到 Jena 命名图中
            Dataset dataset = getTdb2Dataset();
            if (ttlContent != null && !ttlContent.isBlank()) {
                dataset.begin(ReadWrite.WRITE);
                try {
                    Model schemaModel = dataset.getNamedModel(tempModelName);

                    // 尝试解析完整TTL（含SWRL规则），parseTtlToModel 内部会依次尝试
                    // RDFParser → Model.read() 两种解析方式
                    boolean parsed = parseTtlToModel(ttlContent, schemaModel);
                    if (!parsed) {
                        // 两种方式都失败时，尝试分离加载：先加载去SWRL的Schema部分
                        String cleanedContent = removeSwrlRules(ttlContent);
                        if (cleanedContent != null && !cleanedContent.isBlank()) {
                            parsed = parseTtlToModel(cleanedContent, schemaModel);
                            if (parsed) {
                                log.info("加载: 已跳过SWRL规则部分，成功解析剩余Schema内容");
                            }
                        }
                        // 再单独尝试加载SWRL规则部分
                        if (parsed) {
                            String swrlContent = extractSwrlRules(ttlContent);
                            if (swrlContent != null && !swrlContent.isBlank()) {
                                boolean swrlParsed = parseTtlToModel(swrlContent, schemaModel);
                                if (swrlParsed) {
                                    log.info("SWRL规则单独加载成功");
                                } else {
                                    log.warn("SWRL规则单独加载失败，将仅使用Schema部分");
                                }
                            }
                        }
                    }

                    if (parsed) {
                        long schemaTriples = schemaModel.size();
                        // 统计 TTL 中的个体数
                        final String owlNamedIndividual = "http://www.w3.org/2002/07/owl#NamedIndividual";
                        try (org.apache.jena.query.QueryExecution qe = org.apache.jena.query.QueryExecutionFactory.create(
                                "SELECT (COUNT(DISTINCT ?s) AS ?indCount) WHERE { ?s a <" + owlNamedIndividual + "> }",
                                schemaModel)) {
                            org.apache.jena.query.ResultSet rs = qe.execSelect();
                            if (rs.hasNext()) {
                                ttlIndividuals = rs.next().getLiteral("indCount").getInt();
                            }
                        }
                        // 统计 TTL 中的类数量
                        final String owlClass = "http://www.w3.org/2002/07/owl#Class";
                        try (org.apache.jena.query.QueryExecution qe = org.apache.jena.query.QueryExecutionFactory.create(
                                "SELECT (COUNT(DISTINCT ?c) AS ?classCount) WHERE { ?c a <" + owlClass + "> }",
                                schemaModel)) {
                            org.apache.jena.query.ResultSet rs = qe.execSelect();
                            if (rs.hasNext()) {
                                classCount = rs.next().getLiteral("classCount").getInt();
                            }
                        }
                        // 验证 SWRL 规则是否成功加载
                        long loadedSwrlRuleCount = schemaModel.listStatements(null, RDF.type, schemaModel.createResource("http://www.w3.org/2003/11/swrl#Imp"))
                                .toList().size();
                        swrlRuleCount = (int) loadedSwrlRuleCount;
                        // 验证 SWRL 规则的 body/head 结构完整性
                        long swrlBodyCount = schemaModel.listStatements(null, schemaModel.createProperty("http://www.w3.org/2003/11/swrl#body"), (RDFNode)null)
                                .toList().size();
                        long swrlHeadCount = schemaModel.listStatements(null, schemaModel.createProperty("http://www.w3.org/2003/11/swrl#head"), (RDFNode)null)
                                .toList().size();
                        long classAtomCount = schemaModel.listStatements(null, RDF.type, schemaModel.createResource("http://www.w3.org/2003/11/swrl#ClassAtom"))
                                .toList().size();
                        dataset.commit();
                        log.info("TTL Schema 已加载到临时命名图 {}: {} 个三元组, TTL个体: {} 个, 类: {} 个, SWRL规则: {} 个, body: {} 个, head: {} 个, ClassAtom: {} 个",
                                tempModelName, schemaTriples, ttlIndividuals, classCount, swrlRuleCount, swrlBodyCount, swrlHeadCount, classAtomCount);
                        if (loadedSwrlRuleCount == 0) {
                            log.warn("SWRL规则数量为0，可能是TTL格式不被识别。尝试分离加载SWRL规则...");
                            // 尝试分离加载SWRL规则
                            dataset.begin(ReadWrite.WRITE);
                            try {
                                Model model2 = dataset.getNamedModel(tempModelName);
                                String swrlContent = extractSwrlRules(ttlContent);
                                if (swrlContent != null && !swrlContent.isBlank()) {
                                    boolean swrlParsed = parseTtlToModel(swrlContent, model2);
                                    if (swrlParsed) {
                                        long newSwrlCount = model2.listStatements(null, RDF.type,
                                                model2.createResource("http://www.w3.org/2003/11/swrl#Imp")).toList().size();
                                        swrlRuleCount = (int) newSwrlCount;
                                        log.info("SWRL规则分离加载完成: 当前 SWRL规则 {} 个, 总三元组 {} 个",
                                                newSwrlCount, model2.size());
                                    } else {
                                        log.warn("SWRL规则分离加载也失败");
                                    }
                                } else {
                                    log.warn("未能从TTL内容中提取到SWRL规则文本");
                                }
                                dataset.commit();
                            } catch (Exception ex) {
                                dataset.abort();
                                log.warn("SWRL规则分离加载异常: {}", ex.getMessage());
                            } finally {
                                dataset.end();
                            }
                        }
                        generatedTriples += schemaTriples;
                    } else {
                        dataset.commit();
                        log.warn("加载TTL到Jena失败，将继续加载实例数据");
                    }
                } catch (Exception e) {
                    dataset.abort();
                    log.warn("加载TTL Schema到Jena失败: {}，将继续加载实例数据", e.getMessage());
                } finally {
                    dataset.end();
                }
            } else {
                log.warn("TTL文件内容为空，跳过Schema加载");
            }

            try (Connection jdbcConn = createJdbcConnection(ds)) {
                // 复用上面已获取的 dataset

                for (Map<String, String> tcm : tableClassMappings) {
                    String tableName = tcm.get("tableName");
                    String classIri = tcm.get("classIri");
                    String classLabel = tcm.getOrDefault("classLabel", tableName);

                    MappingSuggestion suggestion = fieldMappings.stream()
                            .filter(fm -> fm.getTableName().equals(tableName))
                            .findFirst()
                            .orElse(null);

                    if (suggestion == null || suggestion.getMappings() == null || suggestion.getMappings().isEmpty()) {
                        log.warn("表 {} 没有字段映射配置，跳过", tableName);
                        continue;
                    }

                    List<MappingSuggestion.FieldMapping> activeMappings = suggestion.getMappings().stream()
                            .filter(fm -> !"removed".equals(fm.getStatus()))
                            .filter(fm -> fm.getColumn() != null && !fm.getColumn().isEmpty())
                            .collect(Collectors.toList());

                    if (activeMappings.isEmpty()) {
                        log.warn("表 {} 没有有效的字段映射，跳过", tableName);
                        continue;
                    }

                    // 探测主键列（用于生成个体 URI）
                    String primaryKeyColumn = detectPrimaryKeyColumn(activeMappings, tableName);

                    // 验证映射的列是否在表中实际存在，过滤掉不存在的列
                    Set<String> actualColumns = getTableColumnNames(jdbcConn, tableName);
                    List<MappingSuggestion.FieldMapping> validMappings = activeMappings.stream()
                            .filter(fm -> actualColumns.contains(fm.getColumn()))
                            .collect(Collectors.toList());
                    if (validMappings.isEmpty()) {
                        String missingCols = activeMappings.stream()
                                .map(MappingSuggestion.FieldMapping::getColumn)
                                .collect(Collectors.joining(", "));
                        log.warn("表 {} 中映射的列都不存在: {}，跳过该表", tableName, missingCols);
                        errors.add(LoadResult.LoadError.builder()
                                .tableName(tableName)
                                .error("列不存在")
                                .detail("表中不包含映射的列: " + missingCols)
                                .build());
                        continue;
                    }
                    List<MappingSuggestion.FieldMapping> removedByInvalid = activeMappings.stream()
                            .filter(fm -> !actualColumns.contains(fm.getColumn()))
                            .collect(Collectors.toList());
                    if (!removedByInvalid.isEmpty()) {
                        String removedCols = removedByInvalid.stream()
                                .map(MappingSuggestion.FieldMapping::getColumn)
                                .collect(Collectors.joining(", "));
                        log.warn("表 {} 中跳过不存在的列: {}", tableName, removedCols);
                    }

                    String selectSql = buildSelectSql(tableName, validMappings, ds);
                    try (PreparedStatement ps = jdbcConn.prepareStatement(selectSql);
                         ResultSet rs = ps.executeQuery()) {

                        int rowIndex = 0;
                        while (rs.next()) {
                            rowIndex++;
                            try {
                                int[] result = processRow(dataset, tempModelName, rs, rowIndex,
                                        classIri, validMappings, prefixes, primaryKeyColumn);
                                generatedIndividuals += result[0];
                                generatedTriples += result[1];
                                loadedRows++;
                            } catch (Exception e) {
                                skippedRows++;
                                LoadResult.LoadError error = LoadResult.LoadError.builder()
                                        .rowIndex(rowIndex)
                                        .tableName(tableName)
                                        .error(e.getClass().getSimpleName())
                                        .detail(e.getMessage())
                                        .build();
                                errors.add(error);
                                log.warn("行 {} 加载失败: {}", rowIndex, e.getMessage());
                            }
                        }
                    }
                }

                // 加载完成，将临时图合并到正式图
                dataset.begin(ReadWrite.WRITE);
                try {
                    Model tempModel = dataset.getNamedModel(tempModelName);
                    Model finalModel = dataset.getNamedModel(modelName);

                    if (loadMode == InstantiationTask.LoadMode.OVERWRITE) {
                        // 全量覆盖：先删除旧数据，再写入新数据
                        if (dataset.containsNamedModel(modelName)) {
                            dataset.removeNamedModel(modelName);
                        }
                        finalModel = dataset.getNamedModel(modelName);
                        finalModel.add(tempModel);
                        log.info("全量覆盖模式: 实例化版本 {} 加载完成，替换正式图 {}", task.getVersion(), modelName);
                    } else {
                        // 增量追加：在已有数据基础上追加新数据
                        // 检查重复个体URI，已存在的跳过
                        long existingTriples = finalModel.size();
                        finalModel.add(tempModel);
                        long newTriples = finalModel.size() - existingTriples;
                        log.info("增量追加模式: 实例化版本 {} 加载完成，正式图 {} 从 {} 三元组增加到 {} 三元组",
                                task.getVersion(), modelName, existingTriples, finalModel.size());
                    }
                    // 删除临时图
                    dataset.removeNamedModel(tempModelName);
                    dataset.commit();
                } catch (Exception e) {
                    dataset.abort();
                    // 清理临时图
                    dataset.begin(ReadWrite.WRITE);
                    try {
                        if (dataset.containsNamedModel(tempModelName)) {
                            dataset.removeNamedModel(tempModelName);
                        }
                        dataset.commit();
                    } catch (Exception ex) {
                        dataset.abort();
                    }
                    throw e;
                } finally {
                    dataset.end();
                }
            }

            // 数据加载完成后，触发 Pellet OWL-DL + SWRL 推理物化
            // 使SWRL规则在TDB2中生效，支持后续SPARQL查询推理结果
            try {
                reasoningService.materializePelletInferences(modelName);
                log.info("Pellet推理物化完成: modelName={}", modelName);
            } catch (Exception e) {
                log.warn("Pellet推理物化失败（非致命）: {}", e.getMessage());
            }

            long durationMs = System.currentTimeMillis() - startTime;

            LoadResult result = LoadResult.builder()
                    .success(true)
                    .message("数据加载完成（含TTL本体Schema）")
                    .loadedRows(loadedRows)
                    .generatedIndividuals(generatedIndividuals)
                    .ttlIndividuals(ttlIndividuals)
                    .totalIndividuals(ttlIndividuals + generatedIndividuals)
                    .classCount(classCount)
                    .swrlRuleCount(swrlRuleCount)
                    .generatedTriples(generatedTriples)
                    .skippedRows(skippedRows)
                    .errorCount(errors.size())
                    .durationMs(durationMs)
                    .errors(errors)
                    .build();

            // 保存结果
            task.setResultInfo(objectMapper.writeValueAsString(result));
            task.setErrorLog(objectMapper.writeValueAsString(errors));
            if (errors.isEmpty()) {
                task.setStatus(InstantiationTask.TaskStatus.COMPLETED);
                task.setCompletedAt(LocalDateTime.now());
            } else {
                task.setStatus(InstantiationTask.TaskStatus.COMPLETED);
                task.setCompletedAt(LocalDateTime.now());
            }
            taskRepository.save(task);

            return result;

        } catch (Exception e) {
            log.error("数据加载失败", e);
            try {
                task.setStatus(InstantiationTask.TaskStatus.FAILED);
                task.setCompletedAt(LocalDateTime.now());
                task.setErrorLog(objectMapper.writeValueAsString(errors));
                taskRepository.save(task);
            } catch (Exception ex) {
                log.error("保存失败状态异常", ex);
            }
            throw new BusinessException("数据加载失败: " + e.getMessage());
        }
    }

    @Override
    public Map<String, Object> executeReasoning(String taskId) {
        InstantiationTask task = getTask(taskId);
        Ontology ontology = ontologyService.findById(task.getOntologyId());

        try {
            Map<String, Object> reasoningConfig = new HashMap<>();
            if (task.getReasoningConfig() != null) {
                reasoningConfig = objectMapper.readValue(task.getReasoningConfig(), new TypeReference<>() {});
            }
            String reasoningMode = (String) reasoningConfig.getOrDefault("reasoningMode", "full");
            String onFailure = (String) reasoningConfig.getOrDefault("onFailure", "warn");

            task.setStatus(InstantiationTask.TaskStatus.REASONING);
            taskRepository.save(task);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("reasoningMode", reasoningMode);

            // 执行Pellet推理
            try {
                ReasoningService.HermiTCheckResult pelletResult =
                        reasoningService.checkConsistencyWithPellet(ontology,
                                ontologyService.findObjectTypes(task.getOntologyId()),
                                ontologyService.findLinkTypes(task.getOntologyId()));

                result.put("consistent", pelletResult.isConsistent());
                result.put("unsatisfiableClasses", pelletResult.getUnsatisfiableClasses());
                result.put("inconsistencies", pelletResult.getInconsistencies());
                result.put("inferredHierarchy", pelletResult.getInferredHierarchy());
                result.put("totalIndividuals", pelletResult.getTotalIndividuals());

                if (!pelletResult.isConsistent()) {
                    switch (onFailure) {
                        case "block":
                            result.put("action", "block");
                            result.put("message", "一致性检查失败，已阻止加载。请修正本体模型后重试。");
                            // 执行回滚
                            rollbackLoad(taskId);
                            break;
                        case "warn":
                            result.put("action", "warn");
                            result.put("message", "一致性检查发现不一致，已保留加载结果但标记告警。");
                            break;
                        case "ignore":
                            result.put("action", "ignore");
                            result.put("message", "一致性检查发现不一致，已忽略。");
                            break;
                    }
                } else {
                    result.put("action", "pass");
                    result.put("message", "一致性检查通过。");
                }
            } catch (Exception e) {
                log.error("Pellet推理失败", e);
                result.put("consistent", null);
                result.put("error", e.getMessage());
                result.put("message", "推理执行失败: " + e.getMessage());
            }

            task.setStatus(InstantiationTask.TaskStatus.COMPLETED);
            task.setCompletedAt(LocalDateTime.now());
            taskRepository.save(task);

            return result;
        } catch (Exception e) {
            log.error("推理验证失败", e);
            throw new BusinessException("推理验证失败: " + e.getMessage());
        }
    }

    @Override
    @Transactional
    public void rollbackLoad(String taskId) {
        InstantiationTask task = getTask(taskId);
        String modelName = task.getJenaModelName();
        if (modelName == null || modelName.isEmpty()) {
            modelName = "inst_" + task.getId();
        }
        String tempModelName = modelName + "_temp";

        Dataset dataset = getTdb2Dataset();
        dataset.begin(ReadWrite.WRITE);
        try {
            // 清理正式图
            if (dataset.containsNamedModel(modelName)) {
                dataset.removeNamedModel(modelName);
                log.info("已回滚实例化任务 {} 的正式图数据 (模型: {})", taskId, modelName);
            }
            // 清理可能残留的临时图
            if (dataset.containsNamedModel(tempModelName)) {
                dataset.removeNamedModel(tempModelName);
                log.info("已清理实例化任务 {} 的临时图 (模型: {})", taskId, tempModelName);
            }
            dataset.commit();
        } catch (Exception e) {
            dataset.abort();
            throw new BusinessException("回滚失败: " + e.getMessage());
        } finally {
            dataset.end();
        }

        task.setStatus(InstantiationTask.TaskStatus.ROLLED_BACK);
        task.setResultInfo(null);
        taskRepository.save(task);
    }

    @Override
    public List<Map<String, Object>> getErrorLog(String taskId) {
        InstantiationTask task = getTask(taskId);
        if (task.getErrorLog() == null || task.getErrorLog().isEmpty()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(task.getErrorLog(), new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new BusinessException("解析错误日志失败: " + e.getMessage());
        }
    }

    @Override
    public List<Map<String, Object>> listTaskHistory(String tenantId) {
        List<InstantiationTask> tasks = taskRepository.findByTenantId(tenantId);
        return tasks.stream().map(t -> {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", t.getId());
            map.put("name", t.getName());
            map.put("ontologyId", t.getOntologyId());
            map.put("datasourceId", t.getDatasourceId());
            map.put("status", t.getStatus().name());
            map.put("currentStep", t.getCurrentStep().name());
            map.put("createdAt", t.getCreatedAt());
            map.put("completedAt", t.getCompletedAt());

            // 错误数概要
            int errorCount = 0;
            if (t.getErrorLog() != null) {
                try {
                    List<?> errors = objectMapper.readValue(t.getErrorLog(), List.class);
                    errorCount = errors.size();
                } catch (Exception ignored) {}
            }
            map.put("errorCount", errorCount);

            // 结果概要
            if (t.getResultInfo() != null) {
                try {
                    map.put("result", objectMapper.readValue(t.getResultInfo(), Map.class));
                } catch (Exception ignored) {}
            }

            return map;
        }).collect(Collectors.toList());
    }

    // ==================== 私有方法 ====================

    private Connection createJdbcConnection(DataSource ds) throws SQLException {
        try {
            Map<String, Object> config = objectMapper.readValue(ds.getConfigJson(), new TypeReference<>() {});
            String url = (String) config.get("url");
            String username = (String) config.getOrDefault("username", "root");
            String password = (String) config.getOrDefault("password", "");

            // 如果没有 url，则从 host/port/database/dbType 拼接
            if (url == null || url.isEmpty()) {
                String host = (String) config.getOrDefault("host", "localhost");
                String port = config.get("port") != null ? config.get("port").toString() : "3306";
                String database = (String) config.getOrDefault("database", "");
                String dbType = (String) config.getOrDefault("dbType", "mysql");

                if (database.isEmpty()) {
                    throw new BusinessException("数据源配置缺少 url 或 database");
                }

                url = buildJdbcUrl(dbType.toLowerCase().trim(), host, port, database);
            }

            return DriverManager.getConnection(url, username, password);
        } catch (JsonProcessingException e) {
            throw new BusinessException("数据源配置解析失败: " + e.getMessage());
        }
    }

    private String buildJdbcUrl(String dbType, String host, String port, String database) {
        return switch (dbType) {
            case "postgresql" -> "jdbc:postgresql://" + host + ":" + port + "/" + database;
            case "mysql" -> "jdbc:mysql://" + host + ":" + port + "/" + database + "?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true";
            default -> "jdbc:" + dbType + "://" + host + ":" + port + "/" + database;
        };
    }

    private String quoteIdentifier(String name) {
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    private String quoteIdentifier(String name, DataSource ds) {
        try {
            Map<String, Object> config = objectMapper.readValue(ds.getConfigJson(), new TypeReference<>() {});
            String dbType = (String) config.getOrDefault("dbType", "");
            String url = (String) config.get("url");
            if (dbType.isEmpty() && url != null) {
                dbType = detectDbTypeFromUrl(url);
            }
            if (dbType.equalsIgnoreCase("mysql")) {
                return "`" + name.replace("`", "``") + "`";
            }
        } catch (Exception ignored) {}
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    private String detectDbTypeFromUrl(String url) {
        if (url == null) return "";
        if (url.contains("mysql")) return "mysql";
        if (url.contains("postgresql") || url.contains("postgres")) return "postgresql";
        return "";
    }

    private long getRowCount(Connection conn, String tableName, DataSource ds) throws SQLException {
        String sql = "SELECT COUNT(*) FROM " + quoteIdentifier(tableName, ds);
        try (java.sql.Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    private Dataset getTdb2Dataset() {
        Dataset dataset = reasoningService.getDataset();
        if (dataset == null) {
            throw new BusinessException("Jena TDB2 未初始化");
        }
        return dataset;
    }

    /**
     * 修复TTL内容中SWRL规则的常见语法错误，使其可被Jena正确解析
     * 
     * 常见问题：AI生成的TTL在 ( ) 集合括号内又显式声明了 "a swrl:AtomList ;" 和 "rdf:first/rdf:rest"，
     * 但 Turtle 的 ( ) 语法已隐含 rdf:first/rdf:rest 结构，不能同时使用两种语法。
     * 
     * 错误写法：swrl:body ( a swrl:AtomList ; rdf:first [ ... ] ; rdf:rest ( a swrl:AtomList ; ... ) )
     * 正确写法1（集合语法）：swrl:body ( [ a swrl:ClassAtom ; ... ] [ a swrl:DatavaluedPropertyAtom ; ... ] )
     * 正确写法2（显式空白节点）：swrl:body [ a swrl:AtomList ; rdf:first [ ... ] ; rdf:rest [ a swrl:AtomList ; ... ] ]
     * 
     * 修复策略：
     * 1. 移除集合括号内的 "a swrl:AtomList ;" 声明（集合已隐含 List 类型）
     * 2. 修复 [ rdf:type rdf:nil ] → rdf:nil
     * 3. 将 ( rdf:first [...] ; rdf:rest (...) ) 格式转为 ( [...] [...] ) 集合格式
     */
    private String fixSwrlTurtleSyntax(String ttlContent) {
        if (ttlContent == null || ttlContent.isEmpty()) {
            return ttlContent;
        }
        // 委托给统一的TTL语法修复工具
        return com.ontomind.common.util.TtlSyntaxFixer.fixAll(ttlContent);
    }

    /**

     * 解析TTL内容到Jena Model，支持容错模式
     * 优先使用 RDFParser（RIOT），失败后回退到 Model.read()（对SWRL规则容错性更好）
     * @return true 如果解析成功
     */
    private boolean parseTtlToModel(String ttlContent, Model model) {
        // 先修复SWRL规则的常见语法错误
        String fixedContent = fixSwrlTurtleSyntax(ttlContent);
        
        // 诊断日志：如果修复前后不同，记录修复后SWRL相关内容
        if (!fixedContent.equals(ttlContent) && fixedContent.contains("swrl:")) {
            int swrlStart = fixedContent.indexOf("swrl:");
            int logStart = Math.max(0, swrlStart - 50);
            int logEnd = Math.min(fixedContent.length(), swrlStart + 500);
            log.info("SWRL语法修复后内容片段: ...{}...", fixedContent.substring(logStart, logEnd).replaceAll("\\s+", " "));
        }
        
        long triplesBefore = model.size();

        // 方式1：使用 RDFParser (RIOT) 解析
        try {
            java.io.ByteArrayInputStream ttlStream = new java.io.ByteArrayInputStream(
                    fixedContent.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            org.apache.jena.riot.RDFParser.create()
                    .source(ttlStream)
                    .lang(org.apache.jena.riot.Lang.TURTLE)
                    .checking(false)
                    .parse(model);
            long addedTriples = model.size() - triplesBefore;
            if (addedTriples > 0) {
                log.info("RDFParser解析TTL成功: 新增 {} 个三元组", addedTriples);
                return true;
            } else {
                log.warn("RDFParser解析TTL未产生任何三元组，尝试Model.read()回退");
            }
        } catch (Exception e) {
            log.warn("RDFParser解析TTL失败，尝试Model.read()回退: {}", e.getMessage());
        }

        // 方式2：回退到 Model.read()，对SWRL规则容错性更好
        try {
            model.read(new java.io.StringReader(fixedContent), null, "TURTLE");
            long addedTriples = model.size() - triplesBefore;
            if (addedTriples > 0) {
                log.info("使用Model.read()回退解析TTL成功: 新增 {} 个三元组", addedTriples);
                return true;
            } else {
                log.warn("Model.read()解析TTL也未产生任何三元组");
            }
        } catch (Exception e2) {
            log.warn("Model.read()解析TTL也失败: {}", e2.getMessage());
        }

        return false;
    }

    /**
     * 从TTL内容中移除SWRL规则部分，保留Schema和个体定义
     * 处理AI生成的SWRL规则Turtle语法错误问题
     */
    private String removeSwrlRules(String ttlContent) {
        // 匹配 SWRL 规则块：从 # ===== SWRL 规则 ===== 到文件末尾，或者逐个规则块
        // SWRL规则特征：声明类型为 swrl:Imp（支持 a swrl:Imp 和 rdf:type swrl:Imp 两种写法）
        String result = ttlContent;

        // 方法1：如果有明确的SWRL注释分隔符，截断到该位置
        int swrlMarker = result.indexOf("# ===== SWRL");
        if (swrlMarker >= 0) {
            // 保留SWRL标记之前的所有内容，加上注释说明
            result = result.substring(0, swrlMarker).trim();
            log.info("已移除SWRL规则部分 (从 '# ===== SWRL' 标记处截断)");
        } else {
            // 方法2：逐行扫描，移除包含 swrl:Imp 的规则块
            // 支持：:Rule_xxx a swrl:Imp / :Rule1 rdf:type swrl:Imp / rule:RecommendXxx a swrl:Imp
            // 以及：:Rule_R4 a swrl:Imp / :Rule1_HuiRu a swrl:Imp / :Rule_PackingLoan a swrl:Imp
            StringBuilder sb = new StringBuilder();
            String[] lines = result.split("\n");
            boolean inSwrlBlock = false;
            boolean swrlRemoved = false;
            java.util.regex.Pattern swrlStartPattern = java.util.regex.Pattern.compile(
                "^[\\w:]+\\s+(a|rdf:type)\\s+swrl:Imp\\s*;.*");
            for (String line : lines) {
                if (swrlStartPattern.matcher(line.trim()).matches()) {
                    inSwrlBlock = true;
                    swrlRemoved = true;
                    continue;
                }
                if (inSwrlBlock && line.trim().endsWith(".") && !line.trim().endsWith(";")) {
                    inSwrlBlock = false;
                    continue;
                }
                if (!inSwrlBlock) {
                    sb.append(line).append("\n");
                }
            }
            if (swrlRemoved) {
                result = sb.toString().trim();
                log.info("已移除SWRL规则块 (逐块移除)");
            }
        }
        return result;
    }

    /**
     * 从TTL内容中提取SWRL规则部分，用于分离加载
     * 提取SWRL规则所需的PREFIX声明和规则块本身
     */
    private String extractSwrlRules(String ttlContent) {
        // 方法1：从SWRL注释分隔符开始提取
        int swrlMarker = ttlContent.indexOf("# ===== SWRL");
        if (swrlMarker >= 0) {
            // 提取前缀声明（PREFIX行）
            StringBuilder prefixes = new StringBuilder();
            String[] lines = ttlContent.substring(0, swrlMarker).split("\n");
            for (String line : lines) {
                if (line.trim().toLowerCase().startsWith("@prefix") || line.trim().toLowerCase().startsWith("prefix")) {
                    prefixes.append(line).append("\n");
                }
            }
            return prefixes.toString() + "\n" + ttlContent.substring(swrlMarker);
        }

        // 方法2：逐行提取包含 swrl:Imp 的规则块
        // 支持：:Rule_xxx a swrl:Imp / :Rule1 rdf:type swrl:Imp / rule:RecommendXxx a swrl:Imp
        // 以及：:Rule_R4 a swrl:Imp / :Rule1_HuiRu a swrl:Imp / :Rule_PackingLoan a swrl:Imp
        StringBuilder prefixes = new StringBuilder();
        StringBuilder swrlBlocks = new StringBuilder();
        String[] lines = ttlContent.split("\n");
        boolean inSwrlBlock = false;
        StringBuilder currentBlock = new StringBuilder();
        java.util.regex.Pattern swrlStartPattern = java.util.regex.Pattern.compile(
            "^[\\w:]+\\s+(a|rdf:type)\\s+swrl:Imp\\s*;.*");

        for (String line : lines) {
            // 收集前缀声明
            if (line.trim().toLowerCase().startsWith("@prefix") || line.trim().toLowerCase().startsWith("prefix")) {
                prefixes.append(line).append("\n");
            }
            // 识别SWRL规则块
            if (swrlStartPattern.matcher(line.trim()).matches()) {
                inSwrlBlock = true;
                currentBlock = new StringBuilder();
                currentBlock.append(line).append("\n");
                continue;
            }
            if (inSwrlBlock) {
                currentBlock.append(line).append("\n");
                if (line.trim().endsWith(".") && !line.trim().endsWith(";")) {
                    inSwrlBlock = false;
                    swrlBlocks.append(currentBlock.toString()).append("\n");
                }
            }
        }

        if (swrlBlocks.length() > 0) {
            return prefixes.toString() + "\n" + swrlBlocks.toString();
        }
        return "";
    }

    private String getTtlContent(Ontology ontology) {
        try {
            if (ontology.getTtlPath() != null) {
                return java.nio.file.Files.readString(java.nio.file.Paths.get(ontology.getTtlPath()));
            }
            return "";
        } catch (Exception e) {
            log.warn("读取TTL文件失败: {}", e.getMessage());
            return "";
        }
    }

    private Map<String, String> extractPrefixes(String ttlContent) {
        Map<String, String> prefixes = new LinkedHashMap<>();
        if (ttlContent == null) return prefixes;
        // 默认前缀
        prefixes.put("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        prefixes.put("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
        prefixes.put("owl", "http://www.w3.org/2002/07/owl#");
        prefixes.put("xsd", "http://www.w3.org/2001/XMLSchema#");

        java.util.regex.Matcher m = java.util.regex.Pattern.compile("@prefix\\s+(\\w+):\\s*<([^>]+)>").matcher(ttlContent);
        while (m.find()) {
            prefixes.put(m.group(1), m.group(2));
        }
        return prefixes;
    }

    /**
     * 获取指定表的所有列名
     */
    private Set<String> getTableColumnNames(Connection conn, String tableName) throws SQLException {
        Set<String> columns = new HashSet<>();
        try (ResultSet rs = conn.getMetaData().getColumns(null, null, tableName, null)) {
            while (rs.next()) {
                columns.add(rs.getString("COLUMN_NAME"));
            }
        }
        return columns;
    }

    private String buildSelectSql(String tableName, List<MappingSuggestion.FieldMapping> mappings, DataSource ds) {
        String cols = mappings.stream()
                .map(MappingSuggestion.FieldMapping::getColumn)
                .filter(c -> c != null && !c.isEmpty())
                .map(c -> quoteIdentifier(c, ds))
                .collect(Collectors.joining(", "));
        if (cols.isEmpty()) {
            throw new BusinessException("表 " + tableName + " 没有有效的列映射配置");
        }
        return "SELECT " + cols + " FROM " + quoteIdentifier(tableName, ds);
    }

    private int[] processRow(Dataset dataset, String modelName, ResultSet rs, int rowIndex,
                             String classIri, List<MappingSuggestion.FieldMapping> mappings,
                             Map<String, String> prefixes, String primaryKeyColumn) throws SQLException {
        dataset.begin(ReadWrite.WRITE);
        Model model = dataset.getNamedModel(modelName);
        Resource individual = null;

        int individualCount = 0;
        int tripleCount = 0;

        try {
            // 构建个体 URI：优先使用主键值，否则使用行号
            String individualUri;
            if (primaryKeyColumn != null) {
                Object pkValue = rs.getObject(primaryKeyColumn);
                if (pkValue != null) {
                    individualUri = classIri + "/" + pkValue.toString().replaceAll("[\\s/#$]", "_");
                } else {
                    individualUri = classIri + "/" + primaryKeyColumn + "_" + rowIndex;
                }
            } else {
                // 使用第一个字段的值
                Object firstValue = mappings.isEmpty() ? null : rs.getObject(mappings.get(0).getColumn());
                if (firstValue != null) {
                    individualUri = classIri + "/" + firstValue.toString().replaceAll("[\\s/#$]", "_");
                } else {
                    individualUri = classIri + "/row_" + rowIndex;
                }
            }

            individual = model.createResource(individualUri);
            model.add(individual, RDF.type, model.createResource(classIri));
            model.add(individual, RDF.type, model.createResource("http://www.w3.org/2002/07/owl#NamedIndividual"));
            tripleCount += 2;
            individualCount += 1;

            for (MappingSuggestion.FieldMapping fm : mappings) {
                Object value = rs.getObject(fm.getColumn());
                if (value == null) continue;

                Property prop = model.createProperty(fm.getPropertyIri());
                RDFNode node;

                if (value instanceof Number) {
                    if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
                        node = model.createTypedLiteral((Number) value, XSDDatatype.XSDinteger);
                    } else {
                        node = model.createTypedLiteral((Number) value, XSDDatatype.XSDdecimal);
                    }
                } else if (value instanceof Boolean) {
                    node = model.createTypedLiteral((Boolean) value);
                } else if (value instanceof java.sql.Date) {
                    node = model.createTypedLiteral(value.toString(), XSDDatatype.XSDdate);
                } else if (value instanceof java.sql.Timestamp) {
                    node = model.createTypedLiteral(value.toString(), XSDDatatype.XSDdateTime);
                } else if (value instanceof java.sql.Time) {
                    node = model.createTypedLiteral(value.toString(), XSDDatatype.XSDtime);
                } else if (value instanceof java.math.BigDecimal) {
                    node = model.createTypedLiteral((java.math.BigDecimal) value);
                } else {
                    node = model.createLiteral(String.valueOf(value));
                }

                model.add(individual, prop, node);
                tripleCount += 1;
            }

            // 定期提交（每100行）
            if (rowIndex % 100 == 0) {
                dataset.commit();
                dataset.end();
                dataset.begin(ReadWrite.WRITE);
            }
        } finally {
            dataset.commit();
            dataset.end();
        }

        return new int[]{individualCount, tripleCount};
    }

    /**
     * 探测主键列名：优先找 id/ID/name/Name/code/Code 等语义主键列
     * 排除 description/comment/note 等描述性字段（这些字段通常不适合作为标识）
     */
    private String detectPrimaryKeyColumn(List<MappingSuggestion.FieldMapping> mappings, String tableName) {
        // 优先级列表（语义主键）
        List<String> pkPatterns = List.of(
                "id", "ID", "Id", "uuid", "UUID", "code", "CODE", "Code",
                "no", "NO", "No", "number", "NUMBER", "Number",
                "name", "NAME", "Name"
        );
        // 排除列表（不适合作为标识的字段）
        List<String> excludePatterns = List.of(
                "description", "desc", "comment", "note", "remark", "memo",
                "content", "text", "detail", "info", "message"
        );

        for (String pk : pkPatterns) {
            for (MappingSuggestion.FieldMapping fm : mappings) {
                String col = fm.getColumn().trim();
                // 检查是否在排除列表中
                String colLower = col.toLowerCase();
                boolean excluded = excludePatterns.stream().anyMatch(ex -> colLower.contains(ex));
                if (excluded) continue;

                if (pk.equalsIgnoreCase(col)) {
                    return col;
                }
                // 支持表名前缀，如 t_company.id -> company_id
                String colNoUnderscore = colLower.replace("_", "");
                if (colNoUnderscore.contains(pk.toLowerCase()) && colNoUnderscore.length() - pk.length() <= 5) {
                    return col;
                }
            }
        }

        // 找到第一个非排除字段作为标识列
        for (MappingSuggestion.FieldMapping fm : mappings) {
            String col = fm.getColumn().trim();
            String colLower = col.toLowerCase();
            boolean excluded = excludePatterns.stream().anyMatch(ex -> colLower.contains(ex));
            if (!excluded) {
                return col;
            }
        }

        // 全部都是排除字段，返回第一个映射
        return mappings.isEmpty() ? null : mappings.get(0).getColumn();
    }

    // ==================== LLM 调用 ====================

    /**
     * 构建表→类映射的默认提示词（公开给前端展示）
     */
    public String buildTableClassMappingPrompt(String datasourceId, String ontologyId) {
        DataSource ds = dataSourceService.getById(datasourceId);
        List<TableSchema> tables = dataSourceService.discoverTables(datasourceId);
        List<ObjectType> objectTypes = ontologyService.findObjectTypes(ontologyId);

        StringBuilder tableInfo = new StringBuilder("## 数据库表结构\n\n");
        for (TableSchema table : tables) {
            tableInfo.append("### 表: ").append(table.getTableName()).append("\n");
            if (table.getColumns() != null) {
                for (TableSchema.ColumnSchema col : table.getColumns()) {
                    tableInfo.append("- ").append(col.getName()).append(" (").append(col.getType()).append(")");
                    if (col.getComment() != null && !col.getComment().isEmpty()) {
                        tableInfo.append(": ").append(col.getComment());
                    }
                    tableInfo.append("\n");
                }
            }
            tableInfo.append("\n");
        }

        StringBuilder classInfo = new StringBuilder("## 本体模型类定义\n\n");
        for (ObjectType ot : objectTypes) {
            classInfo.append("- IRI: ").append(ot.getIri());
            classInfo.append(", Label: ").append(ot.getLabel());
            if (ot.getDescription() != null) {
                classInfo.append(", 描述: ").append(ot.getDescription());
            }
            if (ot.getPropertiesJson() != null) {
                classInfo.append(", 数据属性: ").append(ot.getPropertiesJson());
            }
            classInfo.append("\n");
        }

        return formatTableClassMappingPrompt(tableInfo.toString(), classInfo.toString());
    }

    @Override
    public SseEmitter suggestTableClassMappingStream(String datasourceId, String ontologyId,
                                                      String providerId, String modelId, String customPrompt,
                                                      String customUserPrompt) {
        // 超时 15 分钟（DeepSeek Reasoner 思考时间较长）
        SseEmitter emitter = new SseEmitter(900_000L);
        emitter.onTimeout(emitter::complete);
        emitter.onError(e -> log.warn("SseEmitter 连接异常: {}", e.getMessage()));

        ASYNC_EXECUTOR.submit(() -> {
            try {
                // 系统提示词（可由前端自定义覆盖）
                String systemPrompt = "你是本体工程专家，擅长数据库表结构与本体模型的语义映射。请严格按照要求的JSON格式输出，不要输出多余内容。所有输出必须是合法JSON。思考推理要简短精炼，不要逐字段展开分析，直接根据语义对应关系快速判断并输出JSON结果。";
                if (customPrompt != null && !customPrompt.trim().isEmpty()) {
                    systemPrompt = customPrompt.trim();
                }
                String userPrompt;
                if (customUserPrompt != null && !customUserPrompt.trim().isEmpty()) {
                    userPrompt = customUserPrompt.trim();
                } else {
                    userPrompt = buildTableClassMappingPrompt(datasourceId, ontologyId);
                }
                emitter.send(SseEmitter.event()
                        .name("system_prompt")
                        .data(objectMapper.writeValueAsString(Map.of(
                                "systemPrompt", systemPrompt,
                                "userPrompt", userPrompt
                        ))));

                // 获取模型供应商
                ModelProvider provider;
                if (providerId != null && !providerId.isEmpty()) {
                    provider = modelConfigService.findAllProviders().stream()
                            .filter(p -> p.getId().equals(providerId))
                            .findFirst()
                            .orElse(modelConfigService.findActiveProviders().get(0));
                } else {
                    List<ModelProvider> providers = modelConfigService.findActiveProviders();
                    if (providers == null || providers.isEmpty()) {
                        emitter.send(SseEmitter.event()
                                .name("error")
                                .data("{\"message\":\"未配置大模型供应商，请在模型管理中配置\"}"));
                        emitter.complete();
                        return;
                    }
                    provider = providers.get(0);
                }

                String resolvedModelId = (modelId != null && !modelId.isEmpty()) ? modelId : "default";

                // 从模型配置中读取 max_tokens（以模型管理页面配置为准，不硬编码默认值）
                Integer maxTokens = null;
                ModelConfig modelConfig = modelConfigService.findModelConfig(provider.getId(), resolvedModelId);
                if (modelConfig != null && modelConfig.getMaxTokens() != null) {
                    maxTokens = modelConfig.getMaxTokens();
                    log.info("使用模型配置 max_tokens: {} (provider={}, model={})", maxTokens, provider.getName(), resolvedModelId);
                } else {
                    log.warn("未找到模型配置, 不设置 max_tokens (provider={}, model={})", provider.getName(), resolvedModelId);
                }

                // 构建流式请求
                String chatUrl;
                String type = provider.getType().name();
                String apiUrl = provider.getApiUrl();
                // 智能处理 API URL：如果已包含完整路径则直接使用，否则追加端点
                if (apiUrl.contains("/chat/completions")) {
                    chatUrl = apiUrl;
                } else if ("DEEPSEEK".equalsIgnoreCase(type)) {
                    chatUrl = apiUrl + "/chat/completions";
                } else if ("QWEN".equalsIgnoreCase(type)) {
                    chatUrl = apiUrl + "/services/aigc/text-generation/generation";
                } else {
                    chatUrl = apiUrl + "/chat/completions";
                }

                Map<String, Object> requestBody = new LinkedHashMap<>();
                requestBody.put("model", resolvedModelId);
                requestBody.put("messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)
                ));
                requestBody.put("temperature", 0.1);
                if (maxTokens != null) {
                    requestBody.put("max_tokens", maxTokens);
                }
                requestBody.put("stream", true);

                // 发送开始事件
                emitter.send(SseEmitter.event().name("status").data("{\"status\":\"started\",\"provider\":\"" + provider.getName() + "\",\"model\":\"" + resolvedModelId + "\"}"));

                // 使用流式请求（共享连接池）
                java.net.http.HttpClient httpClient = SHARED_HTTP_CLIENT;
                java.net.http.HttpRequest.Builder reqBuilder = java.net.http.HttpRequest.newBuilder()
                        .uri(java.net.URI.create(chatUrl))
                        .header("Content-Type", "application/json")
                        .timeout(java.time.Duration.ofMinutes(15));

                if (provider.getApiKey() != null && !provider.getApiKey().isEmpty()) {
                    reqBuilder.header("Authorization", "Bearer " + provider.getApiKey());
                }

                reqBuilder.POST(java.net.http.HttpRequest.BodyPublishers.ofString(
                        objectMapper.writeValueAsString(requestBody)));

                java.net.http.HttpResponse<java.io.InputStream> response =
                        httpClient.send(reqBuilder.build(), java.net.http.HttpResponse.BodyHandlers.ofInputStream());

                if (response.statusCode() != 200) {
                    String errBody = new String(response.body().readAllBytes());
                    emitter.send(SseEmitter.event()
                            .name("error")
                            .data("{\"message\":\"大模型返回错误: " + response.statusCode() + ", " + errBody.replace("\"", "'") + "\"}"));
                    emitter.complete();
                    return;
                }

                // 逐行读取 SSE 流
                StringBuilder fullContent = new StringBuilder();
                StringBuilder reasoningContent = new StringBuilder();
                boolean hasReasoning = false;
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(response.body(), java.nio.charset.StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("data: ")) {
                            String data = line.substring(6).trim();
                            if ("[DONE]".equals(data)) {
                                break;
                            }
                            try {
                                Map<String, Object> chunk = objectMapper.readValue(data, new TypeReference<>() {});
                                List<Map<String, Object>> choices = (List<Map<String, Object>>) chunk.get("choices");
                                if (choices != null && !choices.isEmpty()) {
                                    Map<String, Object> delta = (Map<String, Object>) choices.get(0).get("delta");
                                    if (delta != null) {
                                        // DeepSeek Reasoner (R1) 模型返回 reasoning_content 思考过程
                                        String reasoning = (String) delta.get("reasoning_content");
                                        if (reasoning != null && !reasoning.isEmpty()) {
                                            hasReasoning = true;
                                            reasoningContent.append(reasoning);
                                            emitter.send(SseEmitter.event()
                                                    .name("chunk")
                                                    .data(objectMapper.writeValueAsString(Map.of("content", reasoning, "type", "reasoning"))));
                                        }
                                        // 最终答案内容
                                        String content = (String) delta.get("content");
                                        if (content != null) {
                                            fullContent.append(content);
                                            emitter.send(SseEmitter.event()
                                                    .name("chunk")
                                                    .data(objectMapper.writeValueAsString(Map.of("content", content, "type", "content"))));
                                        }
                                    }
                                }
                            } catch (Exception parseEx) {
                                // 跳过无法解析的行或emitter已关闭
                            }
                        }
                    }
                }

                // 解析结果并发送
                String llmResponse = fullContent.toString();
                String reasoning = reasoningContent.toString();
                // 如果 fullContent 为空但 reasoning 有内容，尝试从 reasoning 中提取 JSON
                if (llmResponse.trim().isEmpty() && !reasoning.trim().isEmpty()) {
                    log.warn("LLM 返回的 content 为空，尝试从 reasoning_content 中提取 JSON 结果");
                    // 先尝试从 reasoning 的 markdown 代码块中提取
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("```(?:json)?\\s*\\n([\\s\\S]*?)\\n?```").matcher(reasoning);
                    if (m.find()) {
                        String block = m.group(1).trim();
                        if (block.startsWith("[") && block.endsWith("]")) {
                            llmResponse = block;
                        }
                    }
                    // 如果代码块提取失败，尝试找到最后一个 JSON 数组
                    if (llmResponse.trim().isEmpty()) {
                        int lastBracket = reasoning.lastIndexOf('[');
                        int endIdx = reasoning.lastIndexOf(']');
                        if (lastBracket >= 0 && endIdx > lastBracket) {
                            llmResponse = reasoning.substring(lastBracket, endIdx + 1);
                        }
                    }
                }
                // 如果 fullContent 不为空但也包含推理文本，尝试从中提取 JSON
                if (!llmResponse.trim().isEmpty() && !llmResponse.trim().startsWith("[")) {
                    String extracted = extractJson(llmResponse);
                    if (!extracted.equals("[]")) {
                        llmResponse = extracted;
                    }
                }
                try {
                    List<Map<String, String>> mappings = parseTableClassMappingResponse(llmResponse);
                    // 如果JSON解析结果为空，尝试从推理文本中提取映射
                    if (mappings.isEmpty() && !reasoning.trim().isEmpty()) {
                        log.warn("JSON解析结果为空，尝试从推理文本中提取映射关系");
                        mappings = extractMappingsFromReasoning(reasoning);
                        if (!mappings.isEmpty()) {
                            log.info("从推理文本中成功提取 {} 条映射关系", mappings.size());
                        }
                    }
                    emitter.send(SseEmitter.event()
                            .name("result")
                            .data(objectMapper.writeValueAsString(Map.of("mappings", mappings))));
                } catch (Exception e) {
                    // JSON解析完全失败，尝试从推理文本提取
                    List<Map<String, String>> fallbackMappings = new java.util.ArrayList<>();
                    if (!reasoning.trim().isEmpty()) {
                        log.warn("JSON解析失败，尝试从推理文本中提取映射关系");
                        fallbackMappings = extractMappingsFromReasoning(reasoning);
                        if (!fallbackMappings.isEmpty()) {
                            log.info("从推理文本中成功提取 {} 条映射关系", fallbackMappings.size());
                        }
                    }
                    if (!fallbackMappings.isEmpty()) {
                        emitter.send(SseEmitter.event()
                                .name("result")
                                .data(objectMapper.writeValueAsString(Map.of("mappings", fallbackMappings, "source", "reasoning_fallback"))));
                    } else {
                        emitter.send(SseEmitter.event()
                                .name("result")
                                .data(objectMapper.writeValueAsString(Map.of("rawContent", llmResponse, "parseError", e.getMessage()))));
                    }
                }

                // result 发送完毕后再发送 done 事件
                try { emitter.send(SseEmitter.event().name("done").data("{\"status\":\"done\"}")); } catch (Exception ignored) {}
                emitter.complete();
            } catch (Exception e) {
                log.error("流式推荐映射失败", e);
                try {
                    emitter.send(SseEmitter.event()
                            .name("error")
                            .data("{\"message\":\"" + e.getMessage().replace("\"", "'") + "\"}"));
                    emitter.complete();
                } catch (Exception ex) {
                    emitter.completeWithError(ex);
                }
            }
        });

        return emitter;
    }

    private String callLlm(String prompt) {
        try {
            // 获取活跃的模型供应商配置
            List<ModelProvider> providers = modelConfigService.findActiveProviders();
            if (providers == null || providers.isEmpty()) {
                throw new BusinessException("未配置大模型供应商，请在模型管理中配置");
            }
            ModelProvider provider = providers.get(0);
            String apiUrl = provider.getApiUrl();
            String apiKey = provider.getApiKey();
            String type = provider.getType().name();

            // 构建 API URL
            String chatUrl;
            // 智能处理 API URL：如果已包含完整路径则直接使用，否则追加端点
            if (apiUrl.contains("/chat/completions")) {
                chatUrl = apiUrl;
            } else if ("deepseek".equalsIgnoreCase(type)) {
                chatUrl = apiUrl + "/chat/completions";
            } else if ("qwen".equalsIgnoreCase(type)) {
                chatUrl = apiUrl + "/services/aigc/text-generation/generation";
            } else {
                chatUrl = apiUrl + "/chat/completions";
            }

            // 从模型配置中读取 max_tokens（以模型管理页面配置为准，不硬编码默认值）
            Integer maxTokens = null;
            ModelConfig modelConfig = modelConfigService.findModelConfig(provider.getId(), "default");
            if (modelConfig != null && modelConfig.getMaxTokens() != null) {
                maxTokens = modelConfig.getMaxTokens();
            }

            // 构建请求体
            Map<String, Object> requestBody = new LinkedHashMap<>();
            requestBody.put("model", "default");
            requestBody.put("messages", List.of(
                    Map.of("role", "system", "content", "你是本体工程专家，擅长数据库表结构与本体模型的语义映射。请严格按照要求的JSON格式输出，不要输出多余内容。所有输出必须是合法JSON。"),
                    Map.of("role", "user", "content", prompt)
            ));
            requestBody.put("temperature", 0.1);
            if (maxTokens != null) {
                requestBody.put("max_tokens", maxTokens);
            }

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            if (apiKey != null && !apiKey.isEmpty()) {
                headers.set("Authorization", "Bearer " + apiKey);
            }

            RestTemplate restTemplate = SHARED_REST_TEMPLATE;
            HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);

            ResponseEntity<String> response = restTemplate.exchange(chatUrl, HttpMethod.POST, entity, String.class);
            String responseBody = response.getBody();

            // 解析 OpenAI 兼容格式
            Map<String, Object> responseMap = objectMapper.readValue(responseBody, new TypeReference<>() {});
            List<Map<String, Object>> choices = (List<Map<String, Object>>) responseMap.get("choices");
            if (choices != null && !choices.isEmpty()) {
                Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
                return (String) message.get("content");
            }

            throw new BusinessException("大模型返回格式异常");
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("调用大模型失败", e);
            throw new BusinessException("调用大模型失败: " + e.getMessage());
        }
    }

    private String formatTableClassMappingPrompt(String tableInfo, String classInfo) {
        return String.format("""
                你是本体工程专家，请根据以下信息，将本体数据属性与关系数据库表列根据语义理解进行自动匹配：

                %s

                %s

                ## 映射规则
                1. 优先按语义相似度匹配（列名/注释 vs 属性标签/IRI）
                2. 一张表只能映射到一个类，一个类可以被多张表映射
                3. 考虑列的数据类型与属性的数据类型是否兼容
                4. 如果存在列名前缀（如 t_、tbl_），请忽略前缀再进行匹配
                5. 给出匹配置信度(0-1)和匹配理由

                ## 输出要求（非常重要）
                1. 思考过程请尽量简短，直接根据列名和属性标签的语义对应关系给出判断，不要逐字段展开详细分析。
                2. 你必须在最后输出一个完整的JSON数组作为最终结果。
                3. 每个映射对象代表一个"本体数据属性 → 数据库列字段"的对应关系，必须包含以下字段：
                   - tableName: 数据库表名（字符串）
                   - classIri: 本体类的完整IRI（字符串）
                   - classLabel: 本体类的标签（字符串）
                   - propertyIri: 数据属性的完整IRI（字符串）
                   - propertyLabel: 数据属性的标签（字符串）
                   - columnName: 数据库表列名（字符串）
                   - confidence: 匹配置信度，范围0到1（数字）
                   - reason: 置信度评估说明，一句话解释匹配依据（字符串）
                4. 不要输出单独的"表→类"对应关系行，只输出"属性→列字段"的映射行
                5. 忽略纯技术字段（如 created_at, updated_at, version, tenant_id 等审计/系统字段），不要为其生成映射。

                如果某个列没有合适的属性对应，也请给出最佳猜测。

                最终输出格式（直接输出JSON代码块，不要有其他任何额外文字在JSON之后）：
                ```json
                [
                  {"tableName": "biz_customer_profile", "classIri": "http://example.org/ontology#Customer", "classLabel": "客户", "propertyIri": "http://example.org/ontology#customerName", "propertyLabel": "客户姓名", "columnName": "name", "confidence": 0.9, "reason": "列name与属性customerName语义一致，类型兼容"},
                  {"tableName": "biz_customer_profile", "classIri": "http://example.org/ontology#Customer", "classLabel": "客户", "propertyIri": "http://example.org/ontology#customerPhone", "propertyLabel": "客户电话", "columnName": "phone", "confidence": 0.85, "reason": "列phone与属性customerPhone语义匹配"}
                ]
                ```
                """, tableInfo, classInfo);
    }

    private String buildFieldMappingPrompt(String tableName, TableSchema tableSchema,
                                           ObjectType objectType, List<ObjectType> allTypes) {
        StringBuilder fieldInfo = new StringBuilder();
        fieldInfo.append("### 数据库表: ").append(tableName).append("\n字段列表:\n");
        if (tableSchema.getColumns() != null) {
            for (TableSchema.ColumnSchema col : tableSchema.getColumns()) {
                fieldInfo.append("- ").append(col.getName()).append(" (").append(col.getType()).append(")");
                if (col.getComment() != null) fieldInfo.append(": ").append(col.getComment());
                fieldInfo.append("\n");
            }
        }

        StringBuilder classProperties = new StringBuilder();
        classProperties.append("### 目标本体类: ").append(objectType.getLabel())
                .append(" (IRI: ").append(objectType.getIri()).append(")\n");

        // 获取此类的数据属性（从propertiesJson）
        if (objectType.getPropertiesJson() != null) {
            try {
                List<Map<String, Object>> props = objectMapper.readValue(
                        objectType.getPropertiesJson(), new TypeReference<>() {});
                classProperties.append("数据属性:\n");
                for (Map<String, Object> prop : props) {
                    classProperties.append("- IRI: ").append(prop.get("iri"))
                            .append(", Label: ").append(prop.get("label"))
                            .append(", DataType: ").append(prop.getOrDefault("dataType", "string"));
                    if (prop.get("description") != null) {
                        classProperties.append(", 描述: ").append(prop.get("description"));
                    }
                    classProperties.append("\n");
                }
            } catch (Exception e) {
                log.warn("解析属性JSON失败: {}", e.getMessage());
            }
        }

        // SQL类型→XSD类型映射参考表
        String typeMappingRef = """
                ### SQL类型→XSD类型映射参考
                INTEGER/BIGINT/SMALLINT/SERIAL → xsd:integer
                DECIMAL/NUMERIC/FLOAT/DOUBLE/REAL → xsd:decimal
                BOOLEAN/BIT → xsd:boolean
                DATE → xsd:date
                TIMESTAMP/DATETIME → xsd:dateTime
                TIME → xsd:time
                VARCHAR/TEXT/CHAR/CLOB → xsd:string
                其他 → xsd:string
                """;

        return String.format("""
                你是本体工程专家，擅长数据库字段与本体数据属性的语义映射。请严格按照要求的JSON格式输出，思考推理要简短精炼，不要逐字段展开详细分析，直接根据语义对应关系快速判断并输出JSON结果。

                %s

                %s

                %s

                ## 映射规则
                1. 字段名/注释与属性标签的语义相似度是核心匹配依据
                2. 必须检查数据类型兼容性（参考上方映射表）
                3. 转换规则包括：直接映射、大小写转换、日期格式转换、枚举映射、字符串拼接/截取、类型转换等
                4. 每个字段尽量找到语义对应的数据属性，如果找不到，用类IRI拼接字段名生成新属性
                5. 忽略纯技术字段（如 created_at, updated_at, version, tenant_id 等审计/系统字段）

                ## 输出要求（非常重要）
                1. 必须在最后输出一个完整的JSON数组作为最终结果。
                2. 每个映射对象代表一个"本体数据属性 → 数据库列字段"的对应关系，包含以下字段：
                   - column: 数据库字段名（字符串）
                   - columnType: 数据库字段类型（字符串）
                   - columnComment: 字段注释（字符串）
                   - propertyIri: 本体属性的完整IRI（字符串）
                   - propertyLabel: 属性标签（字符串）
                   - dataType: 对应XSD数据类型（字符串）
                   - transformRule: 转换规则说明（字符串）
                   - confidence: 匹配置信度，范围0到1（数字）
                   - reason: 置信度评估说明，一句话解释为什么给出该置信度（字符串）
                3. reason字段要体现你对置信度的判断依据，如"字段名与属性标签完全匹配，数据类型兼容"
                4. 不要输出"类→表"的对应关系行，只输出"属性→字段"的映射行

                最终输出格式（直接输出JSON代码块，不要有其他任何额外文字在JSON之后）：
                ```json
                [
                  {"column": "name", "columnType": "varchar", "columnComment": "姓名", "propertyIri": "http://example.org/ontology#PersonName", "propertyLabel": "姓名", "dataType": "xsd:string", "transformRule": "直接映射", "confidence": 0.95, "reason": "字段名与属性标签语义一致，类型均为字符串", "status": "suggested"},
                  {"column": "age", "columnType": "int", "columnComment": "年龄", "propertyIri": "http://example.org/ontology#PersonAge", "propertyLabel": "年龄", "dataType": "xsd:integer", "transformRule": "直接映射", "confidence": 0.90, "reason": "字段注释与属性标签完全匹配，类型兼容", "status": "suggested"}
                ]
                ```
                """, fieldInfo, classProperties, typeMappingRef);
    }

    private List<Map<String, String>> parseTableClassMappingResponse(String llmResponse) {
        String json = extractJson(llmResponse);
        try {
            List<Map<String, String>> mappings = objectMapper.readValue(json, new TypeReference<>() {});
            // 标准化字段名
            return mappings.stream().map(m -> {
                Map<String, String> normalized = new LinkedHashMap<>();
                normalized.put("tableName", m.getOrDefault("tableName", m.getOrDefault("table_name", "")));
                normalized.put("classIri", m.getOrDefault("classIri", m.getOrDefault("class_iri", "")));
                normalized.put("classLabel", m.getOrDefault("classLabel", m.getOrDefault("class_label", "")));
                normalized.put("propertyIri", m.getOrDefault("propertyIri", m.getOrDefault("property_iri", "")));
                normalized.put("propertyLabel", m.getOrDefault("propertyLabel", m.getOrDefault("property_label", "")));
                normalized.put("columnName", m.getOrDefault("columnName", m.getOrDefault("column_name", "")));
                normalized.put("confidence", m.getOrDefault("confidence", "0.5"));
                normalized.put("reason", m.getOrDefault("reason", ""));
                return normalized;
            }).collect(Collectors.toList());
        } catch (Exception e) {
            throw new BusinessException("解析映射结果失败: " + e.getMessage());
        }
    }

    private List<MappingSuggestion.FieldMapping> parseFieldMappingResponse(String llmResponse,
                                                                            String classIri, String classLabel) {
        String json = extractJson(llmResponse);
        try {
            List<Map<String, String>> items = objectMapper.readValue(json, new TypeReference<>() {});
            return items.stream().map(m -> MappingSuggestion.FieldMapping.builder()
                    .column(m.getOrDefault("column", m.getOrDefault("column_name", "")))
                    .columnType(m.getOrDefault("columnType", m.getOrDefault("column_type", "")))
                    .columnComment(m.getOrDefault("columnComment", m.getOrDefault("column_comment", "")))
                    .propertyIri(m.getOrDefault("propertyIri", m.getOrDefault("property_iri", "")))
                    .propertyLabel(m.getOrDefault("propertyLabel", m.getOrDefault("property_label", "")))
                    .dataType(m.getOrDefault("dataType", m.getOrDefault("data_type", "xsd:string")))
                    .transformRule(m.getOrDefault("transformRule", m.getOrDefault("transform_rule", "直接映射")))
                    .confidence(Double.parseDouble(m.getOrDefault("confidence", "0.5")))
                    .reason(m.getOrDefault("reason", ""))
                    .status(m.getOrDefault("status", "suggested"))
                    .build()
            ).collect(Collectors.toList());
        } catch (Exception e) {
            throw new BusinessException("解析字段映射结果失败: " + e.getMessage());
        }
    }

    private String extractJson(String text) {
        if (text == null) return "[]";

        // 尝试直接解析
        String trimmed = text.trim();
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            return trimmed;
        }

        // 尝试从 markdown 代码块提取
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("```(?:json)?\\s*\\n([\\s\\S]*?)\\n?```").matcher(text);
        if (m.find()) {
            String block = m.group(1).trim();
            if (block.startsWith("[") && block.endsWith("]")) return block;
        }

        // 尝试找到 [ ... ] 区间
        int start = text.indexOf('[');
        int end = text.lastIndexOf(']');
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1);
        }

        return "[]";
    }

    /**
     * 从DeepSeek Reasoner的推理文本中提取映射关系
     * 匹配模式如：
     *   "1. biz_customer_profile -> Customer (IRI: http://example.org/ontology#Customer)"
     *   "biz_customer_profile -> Customer"
     *   "1. biz_customer_profile → Customer"
     *   "表名: xxx -> 类名: yyy"
     * 也尝试匹配有置信度的行如：
     *   "1. biz_customer_profile -> Customer  置信度: 0.9"
     */
    private List<Map<String, String>> extractMappingsFromReasoning(String reasoning) {
        List<Map<String, String>> mappings = new java.util.ArrayList<>();
        if (reasoning == null || reasoning.trim().isEmpty()) return mappings;

        String ONTOLOGY_BASE = "http://example.org/ontology#";

        // 模式1: 编号. 表名 -> 类名 (IRI: xxx), 可能带置信度
        // 如 "1. biz_customer_profile -> Customer (IRI: http://example.org/ontology#Customer)" 或
        //    "1. biz_customer_profile -> Customer (置信度: 0.9)"
        java.util.regex.Pattern p1 = java.util.regex.Pattern.compile(
                "\\d+\\.\\s*(\\w+)\\s*[-—→>]+\\s*(\\w+)(?:\\s*\\([^)]*\\))?");

        // 模式2: 表名 -> 类名（不带编号）
        java.util.regex.Pattern p2 = java.util.regex.Pattern.compile(
                "^(?:-|\\*|•|·)?\\s*(\\w+)\\s*[-—→>]+\\s*(\\w+)\\s*[-—→:]*\\s*(\\w+)?", java.util.regex.Pattern.MULTILINE);

        // 先尝试模式1（带编号，更精确）
        java.util.regex.Matcher m1 = p1.matcher(reasoning);
        java.util.Set<String> seen = new java.util.HashSet<>();

        while (m1.find()) {
            String tableName = m1.group(1);
            String className = m1.group(2);
            // 过滤掉非表名的匹配（表名通常包含下划线或特定前缀）
            if (tableName.length() < 3 || className.length() < 2) continue;
            // 过滤掉常见非表名/类名的词
            if (Set.of("我们", "因为", "所以", "这个", "那个", "可以", "可能", "应该",
                    "需要", "没有", "不是", "就是", "但是", "如果", "虽然", "注意",
                    "步骤", "分析", "结论", "置信度", "理由", "理由说明", "对应", "匹配",
                    "映射", "字段", "属性", "标签", "类型", "类名", "表名", "值").contains(tableName)) continue;
            if (seen.contains(tableName)) continue;
            seen.add(tableName);

            Map<String, String> mapping = new LinkedHashMap<>();
            mapping.put("tableName", tableName);
            mapping.put("classIri", ONTOLOGY_BASE + className);
            mapping.put("classLabel", className);
            mapping.put("confidence", "0.8");
            mapping.put("reason", "从AI推理文本中提取");
            mappings.add(mapping);
        }

        // 如果模式1没找到足够的结果，尝试模式2
        if (mappings.size() < 3) {
            java.util.regex.Matcher m2 = p2.matcher(reasoning);
            while (m2.find()) {
                String tableName = m2.group(1);
                String className = m2.group(2);
                if (tableName.length() < 3 || className.length() < 2) continue;
                if (Set.of("我们", "因为", "所以", "这个", "那个", "可以", "可能", "应该",
                        "需要", "没有", "不是", "就是", "但是", "如果", "虽然", "注意",
                        "步骤", "分析", "结论", "置信度", "理由", "对应", "匹配",
                        "映射", "字段", "属性", "标签", "类型").contains(tableName)) continue;
                if (seen.contains(tableName)) continue;
                seen.add(tableName);

                Map<String, String> mapping = new LinkedHashMap<>();
                mapping.put("tableName", tableName);
                mapping.put("classIri", ONTOLOGY_BASE + className);
                mapping.put("classLabel", className);
                mapping.put("confidence", "0.7");
                mapping.put("reason", "从AI推理文本中提取");
                mappings.add(mapping);
            }
        }

        return mappings;
    }

    // ==================== 降级匹配 ====================

    private List<Map<String, String>> fallbackTableClassMapping(List<TableSchema> tables, List<ObjectType> objectTypes) {
        List<Map<String, String>> mappings = new ArrayList<>();

        for (TableSchema table : tables) {
            String tableName = table.getTableName().toLowerCase()
                    .replace("t_", "").replace("_", "");
            ObjectType bestMatch = null;
            int bestScore = 0;

            for (ObjectType ot : objectTypes) {
                String label = ot.getLabel() != null ? ot.getLabel().toLowerCase() : "";
                String localName = extractLocalName(ot.getIri()).toLowerCase();
                int score = 0;

                if (tableName.contains(label) || label.contains(tableName)) score += 3;
                if (tableName.contains(localName) || localName.contains(tableName)) score += 3;

                // 字段名与属性名的交叉匹配
                if (table.getColumns() != null && ot.getPropertiesJson() != null) {
                    try {
                        List<Map<String, Object>> props = objectMapper.readValue(
                                ot.getPropertiesJson(), new TypeReference<>() {});
                        for (TableSchema.ColumnSchema col : table.getColumns()) {
                            String colName = col.getName().toLowerCase();
                            for (Map<String, Object> prop : props) {
                                String propLabel = String.valueOf(prop.getOrDefault("label", "")).toLowerCase();
                                if (colName.contains(propLabel) || propLabel.contains(colName)) score += 1;
                            }
                        }
                    } catch (Exception ignored) {}
                }

                if (score > bestScore) {
                    bestScore = score;
                    bestMatch = ot;
                }
            }

            if (bestMatch != null) {
                Map<String, String> mapping = new LinkedHashMap<>();
                mapping.put("tableName", table.getTableName());
                mapping.put("classIri", bestMatch.getIri());
                mapping.put("classLabel", bestMatch.getLabel());
                mapping.put("confidence", String.valueOf(Math.min(0.9, bestScore * 0.15)));
                mapping.put("reason", "系统自动匹配(名称相似度)");
                mappings.add(mapping);
            }
        }
        return mappings;
    }

    private List<MappingSuggestion.FieldMapping> fallbackFieldMapping(TableSchema tableSchema,
                                                                       ObjectType objectType,
                                                                       String classIri, String classLabel) {
        List<MappingSuggestion.FieldMapping> mappings = new ArrayList<>();

        List<Map<String, Object>> properties = new ArrayList<>();
        if (objectType != null && objectType.getPropertiesJson() != null) {
            try {
                properties = objectMapper.readValue(objectType.getPropertiesJson(), new TypeReference<>() {});
            } catch (Exception ignored) {}
        }

        if (tableSchema.getColumns() != null) {
            for (TableSchema.ColumnSchema col : tableSchema.getColumns()) {
                MappingSuggestion.FieldMapping.FieldMappingBuilder builder = MappingSuggestion.FieldMapping.builder()
                        .column(col.getName())
                        .columnType(col.getType())
                        .columnComment(col.getComment())
                        .status("suggested")
                        .confidence(0.5)
                        .transformRule("直接映射");

                // 尝试按名称匹配
                String colName = col.getName().toLowerCase();
                for (Map<String, Object> prop : properties) {
                    String propLabel = String.valueOf(prop.getOrDefault("label", "")).toLowerCase();
                    String propIri = String.valueOf(prop.getOrDefault("iri", ""));
                    String localName = extractLocalName(propIri).toLowerCase();

                    if (colName.equals(propLabel) || colName.equals(localName)
                            || colName.contains(propLabel) || propLabel.contains(colName)) {
                        builder.propertyIri(propIri)
                               .propertyLabel(String.valueOf(prop.getOrDefault("label", localName)))
                               .dataType(String.valueOf(prop.getOrDefault("dataType", mapSqlTypeToXsd(col.getType()))))
                               .confidence(0.7);
                        break;
                    }
                }

                // 如果没有匹配到属性，使用默认
                if (builder.build().getPropertyIri() == null || builder.build().getPropertyIri().isEmpty()) {
                    String defaultIri = classIri + "/" + col.getName();
                    builder.propertyIri(defaultIri)
                           .propertyLabel(col.getComment() != null ? col.getComment() : col.getName())
                           .dataType(mapSqlTypeToXsd(col.getType()));
                }

                mappings.add(builder.build());
            }
        }

        return mappings;
    }

    private String extractLocalName(String iri) {
        if (iri == null) return "";
        int hash = iri.lastIndexOf('#');
        int slash = iri.lastIndexOf('/');
        int sep = Math.max(hash, slash);
        return sep >= 0 ? iri.substring(sep + 1) : iri;
    }

    private String mapSqlTypeToXsd(String sqlType) {
        if (sqlType == null) return "xsd:string";
        String t = sqlType.toLowerCase();
        if (t.contains("int")) return "xsd:integer";
        if (t.contains("bigint")) return "xsd:integer";
        if (t.contains("smallint")) return "xsd:integer";
        if (t.contains("decimal") || t.contains("numeric") || t.contains("float") || t.contains("double") || t.contains("real")) return "xsd:decimal";
        if (t.contains("bool") || t.contains("bit")) return "xsd:boolean";
        if (t.contains("date") && !t.contains("time")) return "xsd:date";
        if (t.contains("timestamp") || t.contains("datetime")) return "xsd:dateTime";
        if (t.contains("time")) return "xsd:time";
        return "xsd:string";
    }

    @Override
    public Map<String, String> buildFieldMappingPromptInfo(String taskId) {
        try {
            InstantiationTask task = getTask(taskId);
            if (task.getTableClassMapping() == null) {
                throw new BusinessException("请先完成表→类映射配置");
            }

            List<Map<String, String>> tableClassMappings =
                    objectMapper.readValue(task.getTableClassMapping(), new TypeReference<>() {});
            DataSource ds = dataSourceService.getById(task.getDatasourceId());
            List<ObjectType> objectTypes = ontologyService.findObjectTypes(task.getOntologyId());

            String systemPrompt = "你是本体工程专家，擅长数据库字段与本体属性的语义映射。请严格按照要求的JSON格式输出，不要输出多余内容。所有输出必须是合法JSON。思考推理要简短精炼，不要逐字段展开详细分析，直接根据语义对应关系快速判断并输出JSON结果。";

            // 取第一张表作为用户提示词预览
            String userPromptPreview = "";
            if (!tableClassMappings.isEmpty()) {
                Map<String, String> first = tableClassMappings.get(0);
                TableSchema tableSchema = dataSourceService.getTableSchema(ds.getId(), first.get("tableName"));
                ObjectType objectType = objectTypes.stream()
                        .filter(ot -> first.get("classIri").equals(ot.getIri()))
                        .findFirst().orElse(null);
                userPromptPreview = buildFieldMappingPrompt(first.get("tableName"), tableSchema, objectType, objectTypes);
            }

            Map<String, String> result = new LinkedHashMap<>();
            result.put("systemPrompt", systemPrompt);
            result.put("userPromptPreview", userPromptPreview);
            result.put("totalTables", String.valueOf(tableClassMappings.size()));
            return result;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("获取字段映射提示词失败: " + e.getMessage());
        }
    }

    @Override
    public SseEmitter suggestFieldPropertyMappingStream(String taskId, String providerId,
                                                        String modelId, String customSystemPrompt) {
        SseEmitter emitter = new SseEmitter(900_000L);
        emitter.onTimeout(emitter::complete);
        emitter.onError(e -> log.warn("SseEmitter 连接异常: {}", e.getMessage()));

        ASYNC_EXECUTOR.submit(() -> {
            try {
                InstantiationTask task = getTask(taskId);
                if (task.getTableClassMapping() == null) {
                    throw new BusinessException("请先完成表→类映射配置");
                }

                List<Map<String, String>> tableClassMappings =
                        objectMapper.readValue(task.getTableClassMapping(), new TypeReference<>() {});
                DataSource ds = dataSourceService.getById(task.getDatasourceId());
                List<ObjectType> objectTypes = ontologyService.findObjectTypes(task.getOntologyId());

                String systemPrompt = (customSystemPrompt != null && !customSystemPrompt.trim().isEmpty())
                        ? customSystemPrompt.trim()
                        : "你是本体工程专家，擅长数据库字段与本体属性的语义映射。请严格按照要求的JSON格式输出，不要输出多余内容。所有输出必须是合法JSON。思考推理要简短精炼，不要逐字段展开详细分析，直接根据语义对应关系快速判断并输出JSON结果。";

                ModelProvider provider = resolveProvider(providerId);
                if (provider == null) {
                    emitter.send(SseEmitter.event()
                            .name("error")
                            .data("{\"message\":\"未配置大模型供应商，请在模型管理中配置\"}"));
                    emitter.complete();
                    return;
                }

                String resolvedModelId = (modelId != null && !modelId.isEmpty()) ? modelId : "default";

                // 发送第一张表的提示词预览
                Map<String, String> firstMapping = tableClassMappings.get(0);
                TableSchema firstTableSchema = dataSourceService.getTableSchema(ds.getId(), firstMapping.get("tableName"));
                ObjectType firstObjectType = objectTypes.stream()
                        .filter(ot -> firstMapping.get("classIri").equals(ot.getIri()))
                        .findFirst().orElse(null);
                String userPromptPreview = buildFieldMappingPrompt(
                        firstMapping.get("tableName"), firstTableSchema, firstObjectType, objectTypes);

                emitter.send(SseEmitter.event().name("system_prompt").data(
                        objectMapper.writeValueAsString(Map.of(
                                "systemPrompt", systemPrompt,
                                "userPromptPreview", userPromptPreview,
                                "totalTables", tableClassMappings.size()
                        ))));

                emitter.send(SseEmitter.event().name("status").data(
                        objectMapper.writeValueAsString(Map.of(
                                "status", "started",
                                "provider", provider.getName(),
                                "model", resolvedModelId,
                                "totalTables", tableClassMappings.size()
                        ))));

                List<MappingSuggestion> allSuggestions = new ArrayList<>();

                for (int i = 0; i < tableClassMappings.size(); i++) {
                    Map<String, String> mapping = tableClassMappings.get(i);
                    String tableName = mapping.get("tableName");
                    String classIri = mapping.get("classIri");
                    String classLabel = mapping.get("classLabel");

                    emitter.send(SseEmitter.event().name("table_start").data(
                            objectMapper.writeValueAsString(Map.of(
                                    "tableIndex", i + 1,
                                    "tableName", tableName,
                                    "classLabel", classLabel != null ? classLabel : tableName
                            ))));

                    TableSchema tableSchema = dataSourceService.getTableSchema(ds.getId(), tableName);
                    ObjectType objectType = objectTypes.stream()
                            .filter(ot -> classIri.equals(ot.getIri()))
                            .findFirst().orElse(null);

                    String userPrompt = buildFieldMappingPrompt(tableName, tableSchema, objectType, objectTypes);
                    String llmResponse = streamLlmCall(emitter, provider, resolvedModelId, systemPrompt, userPrompt);

                    try {
                        List<MappingSuggestion.FieldMapping> fieldMappings =
                                parseFieldMappingResponse(llmResponse, classIri, classLabel);
                        allSuggestions.add(MappingSuggestion.builder()
                                .tableName(tableName).classIri(classIri).classLabel(classLabel)
                                .mappings(fieldMappings).build());
                        emitter.send(SseEmitter.event().name("table_done").data(
                                objectMapper.writeValueAsString(Map.of(
                                        "tableName", tableName,
                                        "classLabel", classLabel != null ? classLabel : tableName,
                                        "mappingCount", fieldMappings.size()
                                ))));
                    } catch (Exception e) {
                        log.warn("解析表 {} 字段映射失败，使用简单匹配: {}", tableName, e.getMessage());
                        List<MappingSuggestion.FieldMapping> fallbackMappings =
                                fallbackFieldMapping(tableSchema, objectType, classIri, classLabel);
                        allSuggestions.add(MappingSuggestion.builder()
                                .tableName(tableName).classIri(classIri).classLabel(classLabel)
                                .mappings(fallbackMappings).build());
                        emitter.send(SseEmitter.event().name("table_done").data(
                                objectMapper.writeValueAsString(Map.of(
                                        "tableName", tableName,
                                        "classLabel", classLabel != null ? classLabel : tableName,
                                        "mappingCount", fallbackMappings.size(),
                                        "fallback", true,
                                        "error", e.getMessage()
                                ))));
                    }
                }

                emitter.send(SseEmitter.event().name("result").data(
                        objectMapper.writeValueAsString(Map.of("suggestions", allSuggestions))));
                emitter.send(SseEmitter.event().name("done").data("{\"status\":\"done\"}"));
                emitter.complete();
            } catch (Exception e) {
                log.error("流式字段映射失败", e);
                try {
                    emitter.send(SseEmitter.event().name("error").data(
                            "{\"message\":\"" + e.getMessage().replace("\"", "'").replace("\n", " ") + "\"}"));
                    emitter.complete();
                } catch (Exception ex) {
                    emitter.completeWithError(ex);
                }
            }
        });

        return emitter;
    }

    private ModelProvider resolveProvider(String providerId) {
        List<ModelProvider> providers = modelConfigService.findActiveProviders();
        if (providers == null || providers.isEmpty()) return null;
        if (providerId != null && !providerId.isEmpty()) {
            return providers.stream().filter(p -> p.getId().equals(providerId))
                    .findFirst().orElse(providers.get(0));
        }
        return providers.get(0);
    }

    private String streamLlmCall(SseEmitter emitter, ModelProvider provider, String modelId,
                                  String systemPrompt, String userPrompt) throws Exception {
        String type = provider.getType().name();
        String apiUrl = provider.getApiUrl();
        String chatUrl;

        // 智能处理 API URL：如果已包含完整路径则直接使用，否则追加端点
        if (apiUrl.contains("/chat/completions")) {
            // 用户配置的 URL 已包含完整路径，直接使用
            chatUrl = apiUrl;
        } else if ("DEEPSEEK".equalsIgnoreCase(type)) {
            chatUrl = apiUrl + "/chat/completions";
        } else if ("QWEN".equalsIgnoreCase(type)) {
            chatUrl = apiUrl + "/services/aigc/text-generation/generation";
        } else {
            // 智谱等 OpenAI 兼容 API：追加 /chat/completions（用户配置基础路径如 /v4）
            chatUrl = apiUrl + "/chat/completions";
        }

        // 从模型配置中读取 max_tokens（以模型管理页面配置为准，不硬编码默认值）
        Integer maxTokens = null;
        ModelConfig modelConfig = modelConfigService.findModelConfig(provider.getId(), modelId);
        if (modelConfig != null && modelConfig.getMaxTokens() != null) {
            maxTokens = modelConfig.getMaxTokens();
        }

        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("model", modelId);
        requestBody.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)
        ));
        requestBody.put("temperature", 0.1);
        if (maxTokens != null) {
            requestBody.put("max_tokens", maxTokens);
        }
        requestBody.put("stream", true);

        java.net.http.HttpClient httpClient = SHARED_HTTP_CLIENT;
        java.net.http.HttpRequest.Builder reqBuilder = java.net.http.HttpRequest.newBuilder()
                .uri(java.net.URI.create(chatUrl))
                .header("Content-Type", "application/json")
                .timeout(java.time.Duration.ofMinutes(15));

        if (provider.getApiKey() != null && !provider.getApiKey().isEmpty()) {
            reqBuilder.header("Authorization", "Bearer " + provider.getApiKey());
        }

        reqBuilder.POST(java.net.http.HttpRequest.BodyPublishers.ofString(
                objectMapper.writeValueAsString(requestBody)));

        java.net.http.HttpResponse<java.io.InputStream> response = httpClient.send(
                reqBuilder.build(), java.net.http.HttpResponse.BodyHandlers.ofInputStream());

        if (response.statusCode() != 200) {
            String errBody = new String(response.body().readAllBytes());
            throw new BusinessException("大模型返回错误: " + response.statusCode() + ", " + errBody);
        }

        StringBuilder fullContent = new StringBuilder();
        StringBuilder reasoningContent = new StringBuilder();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(response.body(), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("data: ")) {
                    String data = line.substring(6).trim();
                    if ("[DONE]".equals(data)) break;
                    try {
                        Map<String, Object> chunk = objectMapper.readValue(data, new TypeReference<>() {});
                        List<Map<String, Object>> choices = (List<Map<String, Object>>) chunk.get("choices");
                        if (choices != null && !choices.isEmpty()) {
                            Map<String, Object> delta = (Map<String, Object>) choices.get(0).get("delta");
                            if (delta != null) {
                                // DeepSeek Reasoner (R1) 模型返回 reasoning_content 思考过程
                                String reasoning = (String) delta.get("reasoning_content");
                                if (reasoning != null && !reasoning.isEmpty()) {
                                    reasoningContent.append(reasoning);
                                    emitter.send(SseEmitter.event()
                                            .name("chunk")
                                            .data(objectMapper.writeValueAsString(Map.of("content", reasoning, "type", "reasoning"))));
                                }
                                // 最终答案内容
                                String content = (String) delta.get("content");
                                if (content != null) {
                                    fullContent.append(content);
                                    emitter.send(SseEmitter.event()
                                            .name("chunk")
                                            .data(objectMapper.writeValueAsString(Map.of("content", content, "type", "content"))));
                                }
                            }
                        }
                    } catch (Exception parseEx) {
                        // 跳过无法解析的行或emitter已关闭
                    }
                }
            }
        }

        // DeepSeek Reasoner 兜底：如果content为空但reasoning有内容，从reasoning中提取JSON
        String result = fullContent.toString().trim();
        if (result.isEmpty() && !reasoningContent.toString().trim().isEmpty()) {
            log.info("streamLlmCall: content为空，尝试从reasoning_content提取JSON（{}字符）", reasoningContent.length());
            String extracted = extractJson(reasoningContent.toString());
            if (!extracted.equals("[]")) {
                result = extracted;
            } else {
                // 将reasoning原文作为fullContent返回，让调用方处理
                result = reasoningContent.toString();
            }
        }
        return result;
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
