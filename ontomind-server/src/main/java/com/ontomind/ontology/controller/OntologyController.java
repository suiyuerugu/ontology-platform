package com.ontomind.ontology.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.common.response.Result;
import com.ontomind.common.util.TtlSyntaxFixer;
import com.ontomind.instantiation.model.InstantiationTask;
import com.ontomind.instantiation.repository.InstantiationTaskRepository;
import com.ontomind.rule.model.BusinessRule;
import com.ontomind.rule.service.RuleService;
import com.ontomind.ontology.model.LinkType;
import com.ontomind.ontology.model.ObjectType;
import com.ontomind.ontology.model.Ontology;
import com.ontomind.ontology.service.OntologyService;
import com.ontomind.ontology.service.reasoning.ReasoningService;
import com.ontomind.connector.model.FileUpload;
import com.ontomind.connector.service.FileUploadService;
import com.ontomind.connector.storage.StorageException;
import com.ontomind.connector.storage.StorageStrategy;
import com.ontomind.connector.storage.StorageStrategyFactory;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.*;

@Slf4j
@RestController
@RequestMapping("/api/v1/ontologies")
@RequiredArgsConstructor
@Tag(name = "本体管理", description = "本体增删改查、Markdown导入提取、TTL管理、实例化及SPARQL查询")
public class OntologyController {

    private final OntologyService ontologyService;
    private final RuleService ruleService;
    private final ReasoningService reasoningService;
    private final InstantiationTaskRepository instantiationTaskRepository;
    private final FileUploadService fileUploadService;
    private final StorageStrategyFactory storageStrategyFactory;
    private final ObjectMapper objectMapper;

    private static final java.net.http.HttpClient SHARED_HTTP_CLIENT = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(30))
            .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
            .version(java.net.http.HttpClient.Version.HTTP_1_1)  // 使用 HTTP/1.1 避免与 FastAPI/uvicorn 的 HTTP/2 兼容性问题
            .build();

    private final ExecutorService sseExecutor = new ThreadPoolExecutor(
            4, 32, 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(256),
            r -> { Thread t = new Thread(r); t.setName("sse-onto-" + Thread.currentThread().getId()); t.setDaemon(true); return t; },
            new ThreadPoolExecutor.CallerRunsPolicy()
    );

    @PreDestroy
    public void destroy() {
        sseExecutor.shutdown();
        try { sseExecutor.awaitTermination(10, TimeUnit.SECONDS); }
        catch (InterruptedException e) { sseExecutor.shutdownNow(); }
    }

    @Value("${file.storage.local.base-dir:./storage}")
    private String storageBaseDir;

    @Value("${agent.base-url:http://localhost:8000}")
    private String agentServiceUrl;

    @PostMapping
    @Operation(summary = "创建本体")
    public Result<Ontology> create(@RequestBody Ontology ontology) {
        return Result.success(ontologyService.create(ontology));
    }

    @GetMapping
    @Operation(summary = "查询所有本体")
    public Result<List<Ontology>> findAll() {
        return Result.success(ontologyService.findAll());
    }

    @GetMapping("/swrl-count")
    @Operation(summary = "统计已实例化的SWRL规则数量")
    public Result<Long> getSwrlRuleCount() {
        return Result.success(reasoningService.countSwrlRules());
    }

    // 已知静态端点名称列表（用于排除 /{id} 的误匹配）
    private static final Set<String> KNOWN_ENDPOINTS = Set.of(
            "import-markdown", "import-markdown-stream", "import", "import-ttl", "save-version", "swrl-count"
    );

    @GetMapping("/{id}")
    @Operation(summary = "查询本体详情")
    public Result<Ontology> findById(@PathVariable String id) {
        // 防止静态端点名被当作 ID 处理（当 GET 请求误到达此端点时）
        if (KNOWN_ENDPOINTS.contains(id)) {
            throw new com.ontomind.common.exception.NotFoundException(
                    "请使用 POST 方法访问此端点: /" + id);
        }
        return Result.success(ontologyService.findById(id));
    }

    @PutMapping("/{id}")
    @Operation(summary = "更新本体")
    public Result<Ontology> update(@PathVariable String id, @RequestBody Ontology ontology) {
        return Result.success(ontologyService.update(id, ontology));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除本体")
    public Result<Void> delete(@PathVariable String id) {
        // 从 TDB2 删除持久化三元组数据
        try {
            reasoningService.deleteModel(id);
        } catch (Exception e) {
            log.warn("删除 TDB2 数据失败: {}", e.getMessage());
        }
        ontologyService.delete(id);
        return Result.success();
    }

    /**
     * 解析路径参数中的本体 ID。
     * 如果传入的是 jenaModelName（inst_{ontologyId}_v{version}），则提取出真正的 ontologyId；
     * 否则原样返回。
     */
    private String resolveOntologyId(String id) {
        if (id != null && id.startsWith("inst_")) {
            // 格式: inst_{ontologyId}_v{version}，去掉 inst_ 前缀
            String rest = id.substring(5);
            // 去掉 _v{version} 后缀（找最后一个 _v）
            int vIndex = rest.lastIndexOf("_v");
            if (vIndex > 0) {
                return rest.substring(0, vIndex);
            }
        }
        return id;
    }

    @GetMapping("/{id}/object-types")
    @Operation(summary = "查询对象类型")
    public Result<List<ObjectType>> findObjectTypes(@PathVariable String id) {
        return Result.success(ontologyService.findObjectTypes(resolveOntologyId(id)));
    }

    @PostMapping("/{id}/object-types")
    @Operation(summary = "创建对象类型")
    public Result<ObjectType> createObjectType(@PathVariable String id, @RequestBody ObjectType objectType) {
        return Result.success(ontologyService.createObjectType(id, objectType));
    }

    @PutMapping("/{id}/object-types/{objectTypeId}")
    @Operation(summary = "更新对象类型")
    public Result<ObjectType> updateObjectType(@PathVariable String id, @PathVariable String objectTypeId,
            @RequestBody ObjectType objectType) {
        return Result.success(ontologyService.updateObjectType(objectTypeId, objectType));
    }

    @DeleteMapping("/{id}/object-types/{objectTypeId}")
    @Operation(summary = "删除对象类型")
    public Result<Void> deleteObjectType(@PathVariable String id, @PathVariable String objectTypeId) {
        ontologyService.deleteObjectType(objectTypeId);
        return Result.success();
    }

    @PutMapping("/{id}/object-types/{objectTypeId}/position")
    @Operation(summary = "更新对象类型位置")
    public Result<ObjectType> updateObjectPosition(
            @PathVariable String id,
            @PathVariable String objectTypeId,
            @RequestBody Map<String, Double> position) {
        return Result.success(ontologyService.updateObjectPosition(objectTypeId, position));
    }

    @GetMapping("/{id}/link-types")
    @Operation(summary = "查询关联类型")
    public Result<List<LinkType>> findLinkTypes(@PathVariable String id) {
        return Result.success(ontologyService.findLinkTypes(resolveOntologyId(id)));
    }

    @PostMapping("/{id}/link-types")
    @Operation(summary = "创建关联类型")
    public Result<LinkType> createLinkType(@PathVariable String id, @RequestBody LinkType linkType) {
        return Result.success(ontologyService.createLinkType(id, linkType));
    }

    @PutMapping("/{id}/link-types/{linkTypeId}")
    @Operation(summary = "更新关联类型")
    public Result<LinkType> updateLinkType(@PathVariable String id, @PathVariable String linkTypeId,
            @RequestBody LinkType linkType) {
        return Result.success(ontologyService.updateLinkType(linkTypeId, linkType));
    }

    @DeleteMapping("/{id}/link-types/{linkTypeId}")
    @Operation(summary = "删除关联类型")
    public Result<Void> deleteLinkType(@PathVariable String id, @PathVariable String linkTypeId) {
        ontologyService.deleteLinkType(linkTypeId);
        return Result.success();
    }

    @PostMapping("/import")
    @Operation(summary = "导入本体")
    public Result<Ontology> importOntology(@RequestBody Map<String, Object> importData) {
        return Result.success(ontologyService.importOntology(importData));
    }

    @PostMapping("/import-ttl")
    @Operation(summary = "直接导入TTL本体模型文件")
    public Result<Ontology> importTtl(
            @RequestParam("fileId") String fileId,
            @RequestParam("name") String name,
            @RequestParam(value = "versionName", required = false) String versionName) throws Exception {
        if (name == null || name.isBlank()) {
            return Result.badRequest("本体模型名称不能为空");
        }

        // 从存储中读取文件内容
        FileUpload fileUpload = fileUploadService.getFileUpload(fileId);
        StorageStrategy storageStrategy;
        if (fileUpload.getStorageType() != null) {
            storageStrategy = storageStrategyFactory.getStrategy(
                    StorageStrategy.StorageType.valueOf(fileUpload.getStorageType().name()));
        } else {
            storageStrategy = storageStrategyFactory.getDefaultStrategy();
        }
        String originalFilename = fileUpload.getOriginalFilename();
        if (originalFilename != null && !originalFilename.toLowerCase().endsWith(".ttl")) {
            return Result.badRequest("请上传 .ttl 格式的本体文件");
        }

        // 读取 TTL 内容
        String ttlContent;
        try (InputStream is = storageStrategy.getFileInputStream(fileUpload.getStoragePath())) {
            ttlContent = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
        log.info("导入 TTL 文件: {}, 原始内容长度: {} 字符", originalFilename, ttlContent.length());

        ttlContent = cleanTtlContent(ttlContent);
        log.info("cleanTtlContent 后长度: {} 字符", ttlContent.length());
        // 打印前 500 字符用于排查
        String preview = ttlContent.length() > 500 ? ttlContent.substring(0, 500) + "..." : ttlContent;
        log.info("cleanTtlContent 后内容预览:\n{}", preview);

        // 刷新 TTL 中的 rdfs:label 和 owl:versionInfo
        ttlContent = updateTtlLabelAndVersion(ttlContent, name, versionName);

        // ===== 解析 TTL 提取类和属性 =====
        int classCount = 0;
        int propertyCount = 0;
        Model jenaModel = null;
        List<ObjectType> parsedObjectTypes = new ArrayList<>();
        List<LinkType> parsedLinkTypes = new ArrayList<>();

        try {
            // 方式一：先用 Jena 解析
            jenaModel = ModelFactory.createDefaultModel();
            jenaModel.read(new java.io.ByteArrayInputStream(ttlContent.getBytes(StandardCharsets.UTF_8)), null, "TURTLE");
            log.info("Jena 解析成功，Model size: {}", jenaModel.size());

            // 提取前缀映射（用于 IRI 展开/缩写）
            java.util.Map<String, String> prefixMap = extractPrefixesFromModel(jenaModel);

            // 收集所有 OWL Class 和 rdfs:Class
            String owlClassUri = "http://www.w3.org/2002/07/owl#Class";
            String rdfsClassUri = "http://www.w3.org/2000/01/rdf-schema#Class";
            Set<org.apache.jena.rdf.model.Resource> classResources = new LinkedHashSet<>();
            jenaModel.listStatements(null, org.apache.jena.vocabulary.RDF.type, (org.apache.jena.rdf.model.RDFNode) null)
                    .filterKeep(s -> s.getObject().isURIResource()
                            && (s.getObject().asResource().getURI().equals(owlClassUri)
                                || s.getObject().asResource().getURI().equals(rdfsClassUri)))
                    .mapWith(org.apache.jena.rdf.model.Statement::getSubject)
                    .filterKeep(org.apache.jena.rdf.model.RDFNode::isURIResource)
                    .forEachRemaining(r -> classResources.add(r));

            // 收集所有 ObjectProperty / DatatypeProperty / AnnotationProperty
            String objPropUri = "http://www.w3.org/2002/07/owl#ObjectProperty";
            String dtPropUri = "http://www.w3.org/2002/07/owl#DatatypeProperty";
            String annPropUri = "http://www.w3.org/2002/07/owl#AnnotationProperty";
            Set<org.apache.jena.rdf.model.Resource> propResources = new LinkedHashSet<>();
            jenaModel.listStatements(null, org.apache.jena.vocabulary.RDF.type, (org.apache.jena.rdf.model.RDFNode) null)
                    .filterKeep(s -> s.getObject().isURIResource()
                            && (s.getObject().asResource().getURI().equals(objPropUri)
                                || s.getObject().asResource().getURI().equals(dtPropUri)
                                || s.getObject().asResource().getURI().equals(annPropUri)))
                    .mapWith(org.apache.jena.rdf.model.Statement::getSubject)
                    .filterKeep(org.apache.jena.rdf.model.RDFNode::isURIResource)
                    .forEachRemaining(r -> propResources.add(r));

            classCount = classResources.size();
            propertyCount = propResources.size();
            log.info("Jena 提取完成: {} 个类, {} 个属性", classCount, propertyCount);

            // 构建 ObjectType 列表
            for (org.apache.jena.rdf.model.Resource classRes : classResources) {
                String iri = classRes.getURI();
                String localName = extractLocalName(iri);
                String label = getStringValue(jenaModel, classRes,
                        "http://www.w3.org/2000/01/rdf-schema#label");
                if (label == null || label.isBlank()) label = localName;

                String parentIri = null;
                org.apache.jena.rdf.model.StmtIterator subIter = jenaModel.listStatements(
                        classRes, jenaModel.getProperty("http://www.w3.org/2000/01/rdf-schema#subClassOf"),
                        (org.apache.jena.rdf.model.RDFNode) null);
                if (subIter.hasNext()) {
                    org.apache.jena.rdf.model.Statement subStmt = subIter.next();
                    if (subStmt.getObject().isURIResource()) {
                        parentIri = subStmt.getObject().asResource().getURI();
                    }
                }

                parsedObjectTypes.add(ObjectType.builder()
                        .iri(iri)
                        .label(label)
                        .parentIri(parentIri)
                        .build());
                log.info("  类: IRI={}, label={}", iri, label);
            }

            // 构建 LinkType 列表
            for (org.apache.jena.rdf.model.Resource propRes : propResources) {
                String iri = propRes.getURI();
                String localName = extractLocalName(iri);
                String label = getStringValue(jenaModel, propRes,
                        "http://www.w3.org/2000/01/rdf-schema#label");
                if (label == null || label.isBlank()) label = localName;

                String sourceType = null, targetType = null;
                org.apache.jena.rdf.model.Statement domStmt = propRes.getProperty(
                        jenaModel.getProperty("http://www.w3.org/2000/01/rdf-schema#domain"));
                if (domStmt != null && domStmt.getObject().isURIResource()) {
                    sourceType = domStmt.getObject().asResource().getURI();
                }
                org.apache.jena.rdf.model.Statement rangeStmt = propRes.getProperty(
                        jenaModel.getProperty("http://www.w3.org/2000/01/rdf-schema#range"));
                if (rangeStmt != null && rangeStmt.getObject().isURIResource()) {
                    targetType = rangeStmt.getObject().asResource().getURI();
                }

                parsedLinkTypes.add(LinkType.builder()
                        .iri(iri)
                        .label(label)
                        .sourceType(sourceType)
                        .targetType(targetType)
                        .build());
                log.info("  属性: IRI={}, label={}", iri, label);
            }

        } catch (Exception e) {
            log.error("Jena 解析 TTL 失败: {}", e.getMessage(), e);
            // Jena 解析失败，尝试用文本方式解析
            log.info("尝试文本方式解析 TTL...");
            try {
                String[] lines = ttlContent.split("\n");
                java.util.Map<String, String> textPrefixMap = extractPrefixesManually(Arrays.asList(lines));
                for (int i = 0; i < lines.length; i++) {
                    String trimmed = lines[i].trim();
                    if (trimmed.contains("a owl:Class") || trimmed.contains("a rdfs:Class")) {
                        String subject = extractSubject(trimmed);
                        if (subject == null || subject.isBlank()) continue;
                        // 跳过 Ontology 本身
                        String fullIri = expandPrefix(subject, textPrefixMap);
                        if (fullIri == null) fullIri = subject;
                        if (fullIri.contains("Ontology")) continue;

                        String label = extractLocalName(fullIri);
                        String parentIri = extractTextProperty(lines, i, "rdfs:subClassOf", textPrefixMap);
                        parsedObjectTypes.add(ObjectType.builder()
                                .iri(fullIri)
                                .label(label)
                                .parentIri(parentIri)
                                .build());
                        classCount++;
                        log.info("  [文本解析] 类: IRI={}", fullIri);
                    } else if (trimmed.contains("a owl:ObjectProperty") || trimmed.contains("a owl:DatatypeProperty")
                            || trimmed.contains("a owl:AnnotationProperty")) {
                        String subject = extractSubject(trimmed);
                        if (subject == null || subject.isBlank()) continue;

                        String fullIri = expandPrefix(subject, textPrefixMap);
                        if (fullIri == null) fullIri = subject;

                        String label = extractLocalName(fullIri);
                        String sourceType = extractTextProperty(lines, i, "rdfs:domain", textPrefixMap);
                        String targetType = extractTextProperty(lines, i, "rdfs:range", textPrefixMap);
                        parsedLinkTypes.add(LinkType.builder()
                                .iri(fullIri)
                                .label(label)
                                .sourceType(sourceType)
                                .targetType(targetType)
                                .build());
                        propertyCount++;
                        log.info("  [文本解析] 属性: IRI={}", fullIri);
                    }
                }
            } catch (Exception e2) {
                log.error("文本方式解析也失败: {}", e2.getMessage(), e2);
            }
        }

        log.info("最终解析结果: {} 个类, {} 个属性", classCount, propertyCount);

        // ---- 查找同名本体的最新版本号 ----
        String nextVersion = "1.0.0";
        List<Ontology> existing = ontologyService.findAll().stream()
                .filter(o -> name.equals(o.getName()))
                .sorted((a, b) -> b.getVersion().compareTo(a.getVersion()))
                .toList();
        if (!existing.isEmpty()) {
            nextVersion = incrementVersion(existing.get(0).getVersion());
        }

        // ---- 修复TTL语法（中文IRI、SWRL语法等），确保Protégé/OWL API可正确识别 ----
        String fixedTtlContent = TtlSyntaxFixer.fixAll(ttlContent);
        if (!fixedTtlContent.equals(ttlContent)) {
            log.info("TTL内容已修复（中文IRI、SWRL语法等）, 原始长度={}, 修复后长度={}", ttlContent.length(), fixedTtlContent.length());
            ttlContent = fixedTtlContent;
        }

        // ---- 保存 TTL 文件 ----
        String ttlDir = storageBaseDir + "/ttl";
        Files.createDirectories(Paths.get(ttlDir));
        String ontologyId = java.util.UUID.randomUUID().toString();
        String ttlPath = ttlDir + "/" + ontologyId + ".ttl";
        Files.writeString(Paths.get(ttlPath), ttlContent, StandardCharsets.UTF_8);

        // ---- 创建本体记录 ----
        Ontology ontology = Ontology.builder()
                .name(name)
                .versionName(versionName)
                .version(nextVersion)
                .classCount(classCount)
                .propertyCount(propertyCount)
                .ttlPath(ttlPath)
                .status(Ontology.Status.draft)
                .build();
        Ontology saved = ontologyService.create(ontology);

        // 自动加载 TTL 到 TDB2 三元组存储，使其立即可查询
        try {
            reasoningService.loadTtlContent(ttlContent, saved.getId());
            saved.setInstantiated(true);
            ontologyService.update(saved.getId(), saved);
            log.info("本体保存并自动加载到TDB2: id={}, name={}", saved.getId(), name);
        } catch (Exception e) {
            log.warn("本体已保存但自动加载TDB2失败（不影响本体保存）: id={}, error={}", saved.getId(), e.getMessage());
        }

        // ---- 将解析出的类和属性写入数据库 ----
        for (ObjectType objectType : parsedObjectTypes) {
            objectType.setOntologyId(saved.getId());
            ontologyService.createObjectType(saved.getId(), objectType);
        }
        for (LinkType linkType : parsedLinkTypes) {
            linkType.setOntologyId(saved.getId());
            ontologyService.createLinkType(saved.getId(), linkType);
        }

        log.info("TTL 导入完成: 本体={}, 类={}, 属性={}", saved.getId(), classCount, propertyCount);
        return Result.success(saved);
    }

    @PostMapping("/{id}/validate")
    @Operation(summary = "验证本体")
    public Result<Map<String, Object>> validate(@PathVariable String id) {
        return Result.success(ontologyService.validate(id));
    }

    @PostMapping("/{id}/auto-fix")
    @Operation(summary = "自动修复本体错误和警告", description = "根据校验结果中用户选择的错误项和警告项自动修复数据库记录和TTL文件")
    public Result<Map<String, Object>> autoFix(@PathVariable String id, @RequestBody Map<String, Object> body) {
        try {
            // 解析错误索引
            @SuppressWarnings("unchecked")
            List<Number> selectedErrorIndices = (List<Number>) body.get("selectedErrorIndices");
            List<Integer> errorIndices = new ArrayList<>();
            if (selectedErrorIndices != null) {
                for (Number n : selectedErrorIndices) {
                    errorIndices.add(n.intValue());
                }
            }

            // 解析警告索引（可选）
            @SuppressWarnings("unchecked")
            List<Number> selectedWarningIndices = (List<Number>) body.get("selectedWarningIndices");
            List<Integer> warningIndices = new ArrayList<>();
            if (selectedWarningIndices != null) {
                for (Number n : selectedWarningIndices) {
                    warningIndices.add(n.intValue());
                }
            }

            // 如果提供了警告索引，使用新的重载方法
            Map<String, Object> result;
            if (!warningIndices.isEmpty()) {
                result = ontologyService.autoFix(id, errorIndices, warningIndices);
            } else {
                result = ontologyService.autoFix(id, errorIndices);
            }
            return Result.success(result);
        } catch (Exception e) {
            log.error("自动修复失败: id={}", id, e);
            return Result.error("自动修复失败: " + e.getMessage());
        }
    }

    @GetMapping("/{id}/export")
    @Operation(summary = "导出本体(TTL)")
    public ResponseEntity<Resource> exportTtl(@PathVariable String id) throws IOException {
        Ontology ontology = ontologyService.findById(id);
        if (ontology.getTtlPath() == null) {
            return ResponseEntity.notFound().build();
        }
        Path filePath = Paths.get(ontology.getTtlPath());
        if (!Files.exists(filePath)) {
            return ResponseEntity.notFound().build();
        }
        Resource resource = new FileSystemResource(filePath);
        String encodedName = URLEncoder.encode(ontology.getName() + "_v" + ontology.getVersion() + ".ttl", StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/turtle"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodedName)
                .body(resource);
    }

    // ===== 新增：Markdown 导入提取 =====

    @PostMapping("/import-markdown")
    @Operation(summary = "导入 Markdown 并提取本体", description = "根据文件ID读取Markdown内容，调用 Agent/LLM 自动提取本体模型")
    public Result<Map<String, Object>> importFromMarkdown(
            @RequestParam("fileId") String fileId,
            @RequestParam(value = "providerId", required = false) String providerId,
            @RequestParam(value = "modelId", required = false) String modelId,
            @RequestParam(value = "systemPrompt", required = false) String systemPrompt) throws Exception {
        // 从存储中读取文件内容
        FileUpload fileUpload = fileUploadService.getFileUpload(fileId);
        StorageStrategy storageStrategy;
        if (fileUpload.getStorageType() != null) {
            storageStrategy = storageStrategyFactory.getStrategy(
                    StorageStrategy.StorageType.valueOf(fileUpload.getStorageType().name()));
        } else {
            storageStrategy = storageStrategyFactory.getDefaultStrategy();
        }
        String filename = fileUpload.getOriginalFilename() != null ? fileUpload.getOriginalFilename() : "";
        String markdownContent;
        try (InputStream is = storageStrategy.getFileInputStream(fileUpload.getStoragePath())) {
            markdownContent = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }

        log.info("接收到 Markdown 文件: {}, 大小: {} 字符, 模型: {}/{}", filename, markdownContent.length(), providerId, modelId);

        // 尝试调用 Agent 服务进行本体提取
        Map<String, Object> extractionResult;
        try {
            extractionResult = callAgentForExtraction(markdownContent, filename, providerId, modelId, systemPrompt);
        } catch (Exception e) {
            log.warn("Agent 调用失败，使用本地规则提取: {}", e.getMessage());
            extractionResult = localRuleExtraction(markdownContent);
        }

        return Result.success(extractionResult);
    }

    @PostMapping(value = "/import-markdown-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "流式导入 Markdown 并提取本体", description = "根据文件ID读取Markdown内容，SSE 实时返回 LLM 生成内容")
    public SseEmitter importFromMarkdownStream(
            @RequestParam("fileId") String fileId,
            @RequestParam(value = "providerId", required = false) String providerId,
            @RequestParam(value = "modelId", required = false) String modelId,
            @RequestParam(value = "systemPrompt", required = false) String systemPrompt,
            jakarta.servlet.http.HttpServletRequest httpRequest) {
        // 优先从 POST body 的 JSON 中读取 systemPrompt（避免 URL 过长导致 431 错误）
        if ((systemPrompt == null || systemPrompt.isBlank())) {
            try {
                String contentType = httpRequest.getContentType();
                if (contentType != null && contentType.contains("application/json")) {
                    String body = new String(httpRequest.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    if (!body.isBlank()) {
                        com.fasterxml.jackson.databind.JsonNode node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
                        if (node.has("systemPrompt")) {
                            systemPrompt = node.get("systemPrompt").asText();
                        }
                    }
                }
            } catch (Exception e) {
                // 忽略 JSON 解析错误，使用 null systemPrompt
            }
        }
        // 使用 final 变量供 lambda 引用
        final String finalSystemPrompt = systemPrompt;
        SseEmitter emitter = new SseEmitter(900_000L); // 15 分钟超时
        sseExecutor.execute(() -> {
            java.util.concurrent.ScheduledExecutorService heartbeatScheduler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
            java.util.concurrent.ScheduledFuture<?> heartbeatFuture = null;
            try {
                heartbeatFuture = heartbeatScheduler.scheduleAtFixedRate(() -> {
                    try {
                        emitter.send(SseEmitter.event().comment("heartbeat"));
                    } catch (Exception ignored) {}
                }, 15, 15, java.util.concurrent.TimeUnit.SECONDS);

                // 从存储中读取文件内容（与 FileUploadController 相同的方式）
                FileUpload fileUpload = fileUploadService.getFileUpload(fileId);
                StorageStrategy storageStrategy;
                if (fileUpload.getStorageType() != null) {
                    storageStrategy = storageStrategyFactory.getStrategy(
                            StorageStrategy.StorageType.valueOf(fileUpload.getStorageType().name()));
                } else {
                    storageStrategy = storageStrategyFactory.getDefaultStrategy();
                }
                String filename = fileUpload.getOriginalFilename() != null ? fileUpload.getOriginalFilename() : "";
                String markdownContent;
                try (InputStream is = storageStrategy.getFileInputStream(fileUpload.getStoragePath())) {
                    markdownContent = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                }

                log.info("Markdown提取本体: fileId={}, filename={}, contentLen={}", fileId, filename, markdownContent.length());

                Map<String, Object> requestBody = new HashMap<>();
                requestBody.put("markdown", markdownContent != null ? markdownContent : "");
                requestBody.put("filename", filename != null ? filename : "");
                if (providerId != null && !providerId.isBlank()) {
                    requestBody.put("provider_id", providerId);
                }
                if (modelId != null && !modelId.isBlank()) {
                    requestBody.put("model_id", modelId);
                }
                if (finalSystemPrompt != null && !finalSystemPrompt.isBlank()) {
                    requestBody.put("system_prompt", finalSystemPrompt);
                }
                String jsonBody = objectMapper.writeValueAsString(requestBody);

                log.info("Markdown提取本体请求: contentLen={}, jsonBodyLen={}, providerId={}, modelId={}",
                        markdownContent.length(), jsonBody.length(), providerId, modelId);

                java.net.http.HttpClient client = SHARED_HTTP_CLIENT;

                java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                        .uri(java.net.URI.create(agentServiceUrl + "/agent/extract-ontology-stream"))
                        .header("Content-Type", "application/json")
                        .POST(java.net.http.HttpRequest.BodyPublishers.ofString(jsonBody))
                        .timeout(java.time.Duration.ofSeconds(900))
                        .build();

                log.info("发送请求到 Agent 服务: {}", agentServiceUrl + "/agent/extract-ontology-stream");
                java.net.http.HttpResponse<InputStream> response = client.send(request,
                        java.net.http.HttpResponse.BodyHandlers.ofInputStream());

                log.info("Agent 服务响应: statusCode={}", response.statusCode());

                int statusCode = response.statusCode();
                if (statusCode != 200) {
                    String errorBody = new String(response.body().readAllBytes(), StandardCharsets.UTF_8);
                    log.error("Agent服务返回非200状态码: status={}, body={}", statusCode, errorBody);
                    Map<String, Object> errorData = new HashMap<>();
                    errorData.put("error", true);
                    // 解析 FastAPI 错误详情，提供更有用的错误信息
                    String errorMessage = "AI服务异常(HTTP " + statusCode + ")";
                    if (errorBody.contains("detail")) {
                        try {
                            com.fasterxml.jackson.databind.JsonNode errorJson = objectMapper.readTree(errorBody);
                            com.fasterxml.jackson.databind.JsonNode detailNode = errorJson.get("detail");
                            if (detailNode != null) {
                                if (detailNode.isArray() && detailNode.size() > 0) {
                                    // FastAPI 422 验证错误格式: [{"msg": "...", "type": "..."}]
                                    StringBuilder details = new StringBuilder();
                                    for (com.fasterxml.jackson.databind.JsonNode d : detailNode) {
                                        String msg = d.has("msg") ? d.get("msg").asText() : "";
                                        String type = d.has("type") ? d.get("type").asText() : "";
                                        if (!msg.isEmpty()) {
                                            if (details.length() > 0) details.append("; ");
                                            details.append(msg);
                                            if (!type.isEmpty()) details.append(" (").append(type).append(")");
                                        }
                                    }
                                    if (details.length() > 0) {
                                        errorMessage = "请求参数验证失败: " + details;
                                    }
                                } else if (detailNode.isTextual()) {
                                    // FastAPI 500 错误格式: {"detail": "本体提取失败: ..."}
                                    String detailText = detailNode.asText();
                                    if (!detailText.isEmpty()) {
                                        errorMessage = detailText;
                                    }
                                }
                            }
                        } catch (Exception parseEx) {
                            log.warn("解析错误详情失败: {}", parseEx.getMessage());
                        }
                    } else if (statusCode == 422) {
                        errorMessage = "AI服务请求格式错误(422): " + (errorBody.length() > 200 ? errorBody.substring(0, 200) + "..." : errorBody);
                    } else if (statusCode == 500 && !errorBody.isEmpty()) {
                        // 尝试从500响应体中提取有用的错误信息
                        String truncated = errorBody.length() > 300 ? errorBody.substring(0, 300) + "..." : errorBody;
                        errorMessage = "AI服务内部错误: " + truncated;
                    }
                    errorData.put("message", errorMessage);
                    emitter.send(SseEmitter.event().data(errorData, MediaType.APPLICATION_JSON));
                    emitter.completeWithError(new RuntimeException("Agent returned HTTP " + statusCode + ": " + errorBody));
                    return;
                }

                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("data:")) {
                            String data = line.substring(5).trim();
                            if (!data.isEmpty()) {
                                log.debug("SSE转发: {}", data.length() > 200 ? data.substring(0, 200) + "..." : data);
                                emitter.send(SseEmitter.event().data(data));
                                if (data.contains("\"done\":true") || data.contains("\"done\": true")) {
                                    log.info("SSE流式提取完成，收到done信号");
                                    break;
                                }
                            }
                        }
                    }
                }
                log.info("SSE emitter complete");
                emitter.complete();
            } catch (java.io.IOException e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                log.error("SSE 流式提取 IOException: {}", msg, e);
                try {
                    String errorMsg;
                    if (e instanceof java.net.ConnectException) {
                        errorMsg = "无法连接Agent服务，请确认Agent已启动";
                    } else if ("closed".equalsIgnoreCase(msg) || msg.toLowerCase().contains("connection")) {
                        errorMsg = "AI模型服务连接中断，请检查模型配置（API地址、密钥）或稍后重试";
                    } else {
                        errorMsg = "AI服务通信异常: " + msg;
                    }
                    Map<String, Object> errorData = new HashMap<>();
                    errorData.put("error", true);
                    errorData.put("message", errorMsg);
                    emitter.send(SseEmitter.event().data(errorData, MediaType.APPLICATION_JSON));
                } catch (Exception ignored) {}
                emitter.completeWithError(e);
            } catch (Exception e) {
                log.error("SSE 流式提取失败", e);
                try {
                    String errorMsg;
                    if (e instanceof java.net.ConnectException) {
                        errorMsg = "无法连接Agent服务，请确认Agent已启动";
                    } else {
                        errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    }
                    Map<String, Object> errorData = new HashMap<>();
                    errorData.put("error", true);
                    errorData.put("message", errorMsg);
                    emitter.send(SseEmitter.event().data(errorData, MediaType.APPLICATION_JSON));
                } catch (Exception ignored) {}
                emitter.completeWithError(e);
            } finally {
                if (heartbeatFuture != null) heartbeatFuture.cancel(false);
                heartbeatScheduler.shutdown();
            }
        });
        return emitter;
    }

    @PostMapping("/{id}/save-extraction")
    @Operation(summary = "保存提取结果为本体")
    public Result<Ontology> saveExtraction(@PathVariable String id, @RequestBody Map<String, Object> extractionData) {
        try {
            return doSaveExtraction(id, extractionData);
        } catch (Exception e) {
            log.error("保存提取结果失败", e);
            String msg = e.getMessage();
            if (msg != null && msg.contains("tm_business_rule_type_check")) {
                return Result.error(500, "保存失败：业务规则类型不支持（数据库约束未包含SWRL类型），请联系管理员执行SQL修复");
            }
            return Result.error(500, "保存提取结果失败: " + (msg != null ? msg : e.getClass().getSimpleName()));
        }
    }

    @SuppressWarnings("unchecked")
    private Result<Ontology> doSaveExtraction(String id, Map<String, Object> extractionData) throws Exception {
        Ontology ontology = ontologyService.findById(id);

        // 生成 TTL 文件
        String ttlContent = (String) extractionData.get("ttlContent");
        if (ttlContent == null || ttlContent.isBlank()) {
            ttlContent = generateTtlFromExtraction(extractionData);
        }
        ttlContent = cleanTtlContent(ttlContent);

        // 修复TTL语法（中文IRI、SWRL语法等），确保Protégé/OWL API可正确识别
        String fixedTtlContent = TtlSyntaxFixer.fixAll(ttlContent);
        if (!fixedTtlContent.equals(ttlContent)) {
            log.info("TTL内容已修复（中文IRI、SWRL语法等）");
            ttlContent = fixedTtlContent;
        }

        // 保存 TTL 文件
        String ttlDir = storageBaseDir + "/ttl";
        String ttlPath = ttlDir + "/" + id + ".ttl";
        try {
            Files.createDirectories(Paths.get(ttlDir));
            Files.writeString(Paths.get(ttlPath), ttlContent, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("TTL 文件写入失败: path={}, error={}", ttlPath, e.getMessage(), e);
            throw new RuntimeException("TTL 文件保存失败: " + e.getMessage(), e);
        }

        // 更新本体元数据
        @SuppressWarnings("unchecked")
        List<Map<String, String>> classes = (List<Map<String, String>>) extractionData.get("classes");
        @SuppressWarnings("unchecked")
        List<Map<String, String>> objProps = (List<Map<String, String>>) extractionData.get("objectProperties");
        @SuppressWarnings("unchecked")
        List<Map<String, String>> dataProps = (List<Map<String, String>>) extractionData.get("dataProperties");

        ontology.setTtlPath(ttlPath);
        ontology.setClassCount(classes != null ? classes.size() : 0);
        ontology.setPropertyCount(((objProps != null ? objProps.size() : 0) + (dataProps != null ? dataProps.size() : 0)));

        Ontology saved = ontologyService.update(id, ontology);

        // 自动加载 TTL 到 TDB2 三元组存储，使其立即可查询
        try {
            reasoningService.loadTtlContent(ttlContent, id);
            saved.setInstantiated(true);
            ontologyService.update(id, saved);
            log.info("本体提取结果已自动加载到TDB2: id={}", id);
        } catch (Exception e) {
            log.warn("本体已保存但自动加载TDB2失败（不影响本体保存）: id={}, error={}", id, e.getMessage());
        }

        // 同时创建对象类型和链接类型记录
        if (classes != null) {
            for (Map<String, String> cls : classes) {
                ObjectType objType = new ObjectType();
                objType.setOntologyId(id);
                objType.setIri(cls.getOrDefault("iri", ""));
                objType.setLabel(cls.getOrDefault("label", ""));
                objType.setParentIri(cls.get("parentIri"));
                objType.setDescription(cls.get("description"));
                ontologyService.createObjectType(id, objType);
            }
        }
        if (objProps != null) {
            for (Map<String, String> prop : objProps) {
                LinkType linkType = new LinkType();
                linkType.setOntologyId(id);
                linkType.setIri(prop.getOrDefault("iri", ""));
                linkType.setLabel(prop.getOrDefault("label", ""));
                linkType.setSourceType(prop.get("domain"));
                linkType.setTargetType(prop.get("range"));
                linkType.setDescription(prop.get("description"));
                ontologyService.createLinkType(id, linkType);
            }
        }
        // 保存业务规则
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rules = (List<Map<String, Object>>) extractionData.get("rules");
        if (rules != null) {
            for (Map<String, Object> rule : rules) {
                String ruleName = rule.getOrDefault("name", "未命名规则").toString();
                String ruleType = rule.getOrDefault("type", "CONDITION").toString();
                String swrlRule = rule.get("swrlRule") != null ? rule.get("swrlRule").toString() : null;
                if (swrlRule != null && !swrlRule.isBlank()) {
                    ruleType = "SWRL";
                }
                String involvedClasses = null;
                Object involvedClassesObj = rule.get("involvedClasses");
                if (involvedClassesObj != null) {
                    involvedClasses = involvedClassesObj instanceof String ? involvedClassesObj.toString() : objectMapper.writeValueAsString(involvedClassesObj);
                }
                String involvedDataProperties = null;
                Object involvedDataPropertiesObj = rule.get("involvedDataProperties");
                if (involvedDataPropertiesObj != null) {
                    involvedDataProperties = involvedDataPropertiesObj instanceof String ? involvedDataPropertiesObj.toString() : objectMapper.writeValueAsString(involvedDataPropertiesObj);
                }
                BusinessRule businessRule = BusinessRule.builder()
                        .ontologyId(id)
                        .name(ruleName)
                        .type(BusinessRule.RuleType.valueOf(ruleType.toUpperCase()))
                        .conditionJson(rule.get("condition") != null ? rule.get("condition").toString() : null)
                        .actionJson(rule.get("action") != null ? rule.get("action").toString() : null)
                        .swrlRule(swrlRule)
                        .involvedClasses(involvedClasses)
                        .involvedDataProperties(involvedDataProperties)
                        .source("自动提取")
                        .confidence(1.0)
                        .status(BusinessRule.RuleStatus.DRAFT)
                        .build();
                ruleService.create(businessRule);
            }
        }

        return Result.success(saved);
    }

    @GetMapping("/{id}/ttl")
    @Operation(summary = "获取本体 TTL 内容")
    public Result<String> getTtlContent(@PathVariable String id) throws IOException {
        Ontology ontology = ontologyService.findById(id);
        if (ontology.getTtlPath() == null || !Files.exists(Paths.get(ontology.getTtlPath()))) {
            return Result.success("");
        }
        return Result.success(Files.readString(Paths.get(ontology.getTtlPath()), StandardCharsets.UTF_8));
    }

    @PutMapping("/{id}/ttl")
    @Operation(summary = "更新本体 TTL 内容")
    public Result<Void> updateTtlContent(@PathVariable String id, @RequestBody Map<String, String> body) {
        Ontology ontology = ontologyService.findById(id);
        String content = body.get("content");
        if (content == null) {
            return Result.error("content 字段不能为空");
        }
        // 确定 TTL 文件存储路径
        Path ttlPath;
        if (ontology.getTtlPath() != null && !ontology.getTtlPath().isBlank()) {
            ttlPath = Paths.get(ontology.getTtlPath());
        } else {
            ttlPath = Paths.get(storageBaseDir, "ttl", id + ".ttl");
            ontology.setTtlPath(ttlPath.toString());
            ontologyService.update(id, ontology);
        }
        try {
            Files.createDirectories(ttlPath.getParent());
            Files.writeString(ttlPath, content, StandardCharsets.UTF_8);
            log.info("TTL 文件已更新: {} ({} bytes)", id, content.length());
            // 同步更新 TDB2 中的三元组数据
            try {
                reasoningService.loadTtlContent(content, id);
                ontology.setInstantiated(true);
                ontologyService.update(id, ontology);
                log.info("TTL 更新后已重新加载到TDB2: id={}", id);
            } catch (Exception tdb2Ex) {
                log.warn("TTL 已更新但重新加载TDB2失败: id={}, error={}", id, tdb2Ex.getMessage());
            }
            return Result.success();
        } catch (IOException e) {
            log.error("TTL 文件写入失败: path={}, error={}", ttlPath, e.getMessage(), e);
            return Result.error("TTL 文件保存失败: " + e.getMessage());
        }
    }

    @PostMapping("/{id}/hermit-reason")
    @Operation(summary = "HermiT OWL 2 DL 推理验证", description = "使用 HermiT 推理器执行完整语义推理：一致性检查、分类、发现隐含关系")
    public Result<Map<String, Object>> hermitReason(@PathVariable String id) {
        try {
            Ontology ontology = ontologyService.findById(id);
            var objectTypes = ontologyService.findObjectTypes(id);
            var linkTypes = ontologyService.findLinkTypes(id);

            ReasoningService.HermiTCheckResult result =
                    reasoningService.checkConsistencyWithHermiT(ontology, objectTypes, linkTypes);

            Map<String, Object> response = new LinkedHashMap<>();
            response.put("consistent", result.isConsistent());
            response.put("inconsistencies", result.getInconsistencies());
            response.put("unsatisfiableClasses", result.getUnsatisfiableClasses());
            response.put("inferredHierarchy", result.getInferredHierarchy());
            response.put("inferredPropertyHierarchy", result.getInferredPropertyHierarchy());
            response.put("equivalentClasses", result.getEquivalentClasses());
            response.put("disjointClasses", result.getDisjointClasses());
            response.put("inferredSuperClasses", result.getInferredSuperClasses());
            response.put("totalIndividuals", result.getTotalIndividuals());
            response.put("inferredIndividualTypes", result.getInferredIndividualTypes());
            response.put("classInstances", result.getClassInstances());
            response.put("propertyCharacteristics", result.getPropertyCharacteristics());
            response.put("inverseProperties", result.getInverseProperties());
            response.put("equivalentProperties", result.getEquivalentProperties());
            response.put("inferredDataPropertyHierarchy", result.getInferredDataPropertyHierarchy());
            response.put("dataPropertyDomains", result.getDataPropertyDomains());
            response.put("swrlRuleResults", result.getSwrlRuleResults());
            response.put("totalClasses", result.getTotalClasses());
            response.put("totalObjectProperties", result.getTotalObjectProperties());
            response.put("totalDatatypeProperties", result.getTotalDatatypeProperties());
            response.put("totalAxioms", result.getTotalAxioms());
            response.put("reasonerName", result.getReasonerName());
            response.put("reasonerVersion", result.getReasonerVersion());
            response.put("preparationTimeMs", result.getPreparationTimeMs());
            return Result.success(response);
        } catch (Exception e) {
            log.error("HermiT 推理失败", e);
            return Result.error("HermiT 推理失败: " + e.getMessage());
        }
    }

    @PostMapping("/{id}/pellet-reason")
    @Operation(summary = "Pellet OWL 2 DL 推理验证", description = "使用 Pellet 推理器执行完整语义推理：一致性检查、分类、发现隐含关系")
    public Result<Map<String, Object>> pelletReason(@PathVariable String id) {
        try {
            Ontology ontology = ontologyService.findById(id);
            var objectTypes = ontologyService.findObjectTypes(id);
            var linkTypes = ontologyService.findLinkTypes(id);

            ReasoningService.HermiTCheckResult result =
                    reasoningService.checkConsistencyWithPellet(ontology, objectTypes, linkTypes);

            Map<String, Object> response = new LinkedHashMap<>();
            response.put("consistent", result.isConsistent());
            response.put("inconsistencies", result.getInconsistencies());
            response.put("unsatisfiableClasses", result.getUnsatisfiableClasses());
            response.put("inferredHierarchy", result.getInferredHierarchy());
            response.put("inferredPropertyHierarchy", result.getInferredPropertyHierarchy());
            response.put("equivalentClasses", result.getEquivalentClasses());
            response.put("disjointClasses", result.getDisjointClasses());
            response.put("inferredSuperClasses", result.getInferredSuperClasses());
            response.put("totalIndividuals", result.getTotalIndividuals());
            response.put("inferredIndividualTypes", result.getInferredIndividualTypes());
            response.put("classInstances", result.getClassInstances());
            response.put("propertyCharacteristics", result.getPropertyCharacteristics());
            response.put("inverseProperties", result.getInverseProperties());
            response.put("equivalentProperties", result.getEquivalentProperties());
            response.put("inferredDataPropertyHierarchy", result.getInferredDataPropertyHierarchy());
            response.put("dataPropertyDomains", result.getDataPropertyDomains());
            response.put("swrlRuleResults", result.getSwrlRuleResults());
            response.put("totalClasses", result.getTotalClasses());
            response.put("totalObjectProperties", result.getTotalObjectProperties());
            response.put("totalDatatypeProperties", result.getTotalDatatypeProperties());
            response.put("totalAxioms", result.getTotalAxioms());
            response.put("reasonerName", result.getReasonerName());
            response.put("reasonerVersion", result.getReasonerVersion());
            response.put("preparationTimeMs", result.getPreparationTimeMs());
            return Result.success(response);
        } catch (Exception e) {
            log.error("Pellet 推理失败", e);
            return Result.error("Pellet 推理失败: " + e.getMessage());
        }
    }

    @PostMapping("/{id}/instantiate")
    @Operation(summary = "实例化本体", description = "将 TTL 加载到推理引擎，用于 SPARQL 查询")
    public Result<Map<String, Object>> instantiate(@PathVariable String id) throws Exception {
        Ontology ontology = ontologyService.findById(id);
        if (ontology.getTtlPath() == null) {
            return Result.success(Map.of("success", false, "message", "该本体没有 TTL 文件，请先导入并提取"));
        }

        String ttlPath = ontology.getTtlPath();
        if (!Files.exists(Paths.get(ttlPath))) {
            return Result.success(Map.of("success", false, "message", "TTL 文件不存在"));
        }

        try {
            // 加载 TTL 到 TDB2 持久化存储（使用数据库 ontologyId 作为 TDB2 命名模型标识）
            reasoningService.loadTtlFile(ttlPath, id);
            ontology.setInstantiated(true);
            ontologyService.update(id, ontology);
            return Result.success(Map.of("success", true, "message", "本体实例化成功，已持久化到 TDB2 三元组存储"));
        } catch (Exception e) {
            log.error("实例化失败", e);
            return Result.success(Map.of("success", false, "message", "实例化失败: " + e.getMessage()));
        }
    }

    @PostMapping("/{id}/sparql")
    @Operation(summary = "执行 SPARQL 查询", description = "对已实例化的本体执行 SPARQL 查询（TDB2 持久化存储）")
    public Result<Map<String, Object>> executeSparql(@PathVariable String id, @RequestBody Map<String, String> body) {
        String query = body.get("query");
        if (query == null || query.isBlank()) {
            return Result.success(Map.of("variables", List.of(), "bindings", List.of()));
        }

        // 优先查找已完成的实例化任务（包含实例数据的命名图），而非纯 TBox 图
        String effectiveModelName = null;
        List<InstantiationTask> tasks = instantiationTaskRepository.findByOntologyId(id);
        Optional<InstantiationTask> completedTask = tasks.stream()
                .filter(t -> t.getStatus() == InstantiationTask.TaskStatus.COMPLETED)
                .max(Comparator.comparing(InstantiationTask::getVersion,
                        Comparator.nullsLast(Comparator.reverseOrder())));
        if (completedTask.isPresent()) {
            effectiveModelName = completedTask.get().getJenaModelName();
            if (effectiveModelName == null || effectiveModelName.isBlank()) {
                effectiveModelName = "inst_" + completedTask.get().getId();
            }
            log.info("找到实例化任务 {} (v{})，使用 TDB2 模型: {}",
                    completedTask.get().getId(), completedTask.get().getVersion(), effectiveModelName);
        } else {
            // 无实例化任务时，使用 ontologyId 作为命名图（TBox only）
            effectiveModelName = id;
            log.info("本体 {} 无已完成实例化任务，直接使用 ontologyId 查询 TDB2", id);
        }

        ReasoningService.SparqlQueryResult queryResult = reasoningService.executeSparqlQuery(effectiveModelName, query);

        // 如果查询失败（模型为空），尝试自动加载 TTL 到 TDB2
        if (!queryResult.isSuccess() && queryResult.getErrorMessage() != null
                && queryResult.getErrorMessage().contains("本体未加载到 TDB2")) {
            log.warn("本体 {} 在命名图 {} 中未找到，尝试自动加载 TTL 到 TDB2", id, effectiveModelName);
            Ontology ont = ontologyService.findById(id);
            if (ont.getTtlPath() != null && Files.exists(Paths.get(ont.getTtlPath()))) {
                try {
                    String ttl = Files.readString(Paths.get(ont.getTtlPath()), StandardCharsets.UTF_8);
                    reasoningService.loadTtlContent(ttl, effectiveModelName);
                    ont.setInstantiated(true);
                    ontologyService.update(id, ont);
                    log.info("本体自动加载到TDB2成功，重新执行查询: id={}, modelName={}", id, effectiveModelName);
                    queryResult = reasoningService.executeSparqlQuery(effectiveModelName, query);
                } catch (Exception autoEx) {
                    log.warn("本体自动加载TDB2失败: id={}, error={}", id, autoEx.getMessage());
                }
            }
        }

        Map<String, Object> result = new HashMap<>();
        result.put("variables", queryResult.getVariables());
        result.put("bindings", queryResult.getResults());
        result.put("success", queryResult.isSuccess());
        if (!queryResult.isSuccess()) {
            result.put("error", queryResult.getErrorMessage());
        }
        return Result.success(result);
    }

    @GetMapping("/{id}/probe-schema")
    @Operation(summary = "探测 TDB2 命名图中的实际类和属性 IRI",
               description = "当 SPARQL 查询返回 0 结果时，调用此接口探测 TDB2 命名图中实际存在的类（rdf:type）和谓词列表")
    public Result<Map<String, Object>> probeSchema(@PathVariable String id) {
        // 确定要探测的命名图（与 executeSparql 相同的逻辑）
        String effectiveModelName = null;
        List<InstantiationTask> tasks = instantiationTaskRepository.findByOntologyId(id);
        Optional<InstantiationTask> completedTask = tasks.stream()
                .filter(t -> t.getStatus() == InstantiationTask.TaskStatus.COMPLETED)
                .max(Comparator.comparing(InstantiationTask::getVersion,
                        Comparator.nullsLast(Comparator.reverseOrder())));
        if (completedTask.isPresent()) {
            effectiveModelName = completedTask.get().getJenaModelName();
            if (effectiveModelName == null || effectiveModelName.isBlank()) {
                effectiveModelName = "inst_" + completedTask.get().getId();
            }
        } else {
            effectiveModelName = id;
        }

        log.info("探测 TDB2 Schema: ontologyId={}, effectiveModelName={}", id, effectiveModelName);

        // 如果命名图为空，尝试自动加载 TTL 到 TDB2（与 SPARQL 查询端点相同的 fallback 逻辑）
        if (!reasoningService.isModelLoaded(effectiveModelName)) {
            log.warn("探测: 本体 {} 在命名图 {} 中未找到，尝试自动加载 TTL 到 TDB2", id, effectiveModelName);
            Ontology ont = ontologyService.findById(id);
            if (ont.getTtlPath() != null && Files.exists(Paths.get(ont.getTtlPath()))) {
                try {
                    String ttl = Files.readString(Paths.get(ont.getTtlPath()), StandardCharsets.UTF_8);
                    reasoningService.loadTtlContent(ttl, effectiveModelName);
                    log.info("探测: 本体自动加载到TDB2成功: id={}, modelName={}", id, effectiveModelName);
                } catch (Exception autoEx) {
                    log.warn("探测: 本体自动加载TDB2失败: id={}, error={}", id, autoEx.getMessage());
                }
            }
        }

        // 使用探测查询获取实际的类和属性
        String probeClasses = "SELECT DISTINCT ?class WHERE { ?s a ?class } ORDER BY ?class";
        String probePredicates = "SELECT DISTINCT ?predicate WHERE { ?s ?predicate ?o } ORDER BY ?predicate";

        ReasoningService.SparqlQueryResult classResult = reasoningService.executeSparqlQuery(effectiveModelName, probeClasses);
        ReasoningService.SparqlQueryResult predResult = reasoningService.executeSparqlQuery(effectiveModelName, probePredicates);

        java.util.List<String> classes = new java.util.ArrayList<>();
        java.util.List<String> predicates = new java.util.ArrayList<>();

        if (classResult.isSuccess() && classResult.getResults() != null) {
            for (Map<String, String> binding : classResult.getResults()) {
                String cls = binding.get("class");
                if (cls != null) classes.add(cls);
            }
        }
        if (predResult.isSuccess() && predResult.getResults() != null) {
            for (Map<String, String> binding : predResult.getResults()) {
                String pred = binding.get("predicate");
                if (pred != null) predicates.add(pred);
            }
        }

        // 过滤掉标准 RDF/OWL 命名空间的谓词和空字符串，只保留业务属性
        java.util.List<String> businessPredicates = predicates.stream()
                .filter(p -> p != null && !p.isBlank() && !p.startsWith("http://www.w3.org/"))
                .toList();

        // 补充：从 TDB2 中查询 owl:ObjectProperty / owl:DatatypeProperty 声明（Schema 定义但未被实例使用的属性）
        String probeObjProps = "PREFIX owl: <http://www.w3.org/2002/07/owl#> SELECT DISTINCT ?prop WHERE { ?prop a owl:ObjectProperty }";
        String probeDataProps = "PREFIX owl: <http://www.w3.org/2002/07/owl#> SELECT DISTINCT ?prop WHERE { ?prop a owl:DatatypeProperty }";
        java.util.Set<String> schemaPredicates = new java.util.LinkedHashSet<>(businessPredicates);

        // 分别记录有实例数据的对象属性和只有Schema定义的对象属性
        java.util.List<String> objPropsWithSchema = new java.util.ArrayList<>();
        java.util.List<String> dataPropsWithSchema = new java.util.ArrayList<>();
        try {
            ReasoningService.SparqlQueryResult objPropResult = reasoningService.executeSparqlQuery(effectiveModelName, probeObjProps);
            if (objPropResult.isSuccess() && objPropResult.getResults() != null) {
                for (Map<String, String> binding : objPropResult.getResults()) {
                    String prop = binding.get("prop");
                    if (prop != null && !prop.isBlank() && !prop.startsWith("http://www.w3.org/")) {
                        schemaPredicates.add(prop);
                        objPropsWithSchema.add(prop);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("探测对象属性失败: {}", e.getMessage());
        }
        try {
            ReasoningService.SparqlQueryResult dataPropResult = reasoningService.executeSparqlQuery(effectiveModelName, probeDataProps);
            if (dataPropResult.isSuccess() && dataPropResult.getResults() != null) {
                for (Map<String, String> binding : dataPropResult.getResults()) {
                    String prop = binding.get("prop");
                    if (prop != null && !prop.isBlank() && !prop.startsWith("http://www.w3.org/")) {
                        schemaPredicates.add(prop);
                        dataPropsWithSchema.add(prop);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("探测数据属性失败: {}", e.getMessage());
        }
        java.util.List<String> allBusinessPredicates = new java.util.ArrayList<>(schemaPredicates);

        // 区分有实例数据的对象属性 vs 只有Schema定义的对象属性
        // businessPredicates 来自 SELECT DISTINCT ?predicate WHERE { ?s ?predicate ?o }，即实际在ABox三元组中使用的谓词
        java.util.Set<String> predicatesWithData = new java.util.HashSet<>(businessPredicates);
        java.util.List<String> objPropsWithData = new java.util.ArrayList<>();
        java.util.List<String> objPropsWithoutData = new java.util.ArrayList<>();
        for (String prop : objPropsWithSchema) {
            if (predicatesWithData.contains(prop)) {
                objPropsWithData.add(prop);
            } else {
                objPropsWithoutData.add(prop);
            }
        }

        // ★ 探测数据属性的实际采样值，帮助 LLM 了解真实数据词汇
        // 对每个有实例数据的数据属性，取前5个不重复的字面量值
        java.util.Map<String, java.util.List<String>> dataPropertySamples = new java.util.LinkedHashMap<>();
        java.util.Set<String> dataPropsWithData = new java.util.LinkedHashSet<>(dataPropsWithSchema);
        dataPropsWithData.retainAll(predicatesWithData); // 只保留有实例数据的数据属性
        for (String propIri : dataPropsWithData) {
            try {
                String localName = propIri.contains("#") ? propIri.substring(propIri.lastIndexOf('#') + 1) : propIri;
                String sampleQuery = String.format(
                    "SELECT DISTINCT ?val WHERE { ?s <%s> ?val } LIMIT 5", propIri);
                ReasoningService.SparqlQueryResult sampleResult = reasoningService.executeSparqlQuery(effectiveModelName, sampleQuery);
                if (sampleResult.isSuccess() && sampleResult.getResults() != null) {
                    java.util.List<String> values = new java.util.ArrayList<>();
                    for (Map<String, String> binding : sampleResult.getResults()) {
                        String val = binding.get("val");
                        if (val != null && !val.isBlank()) {
                            values.add(val);
                        }
                    }
                    if (!values.isEmpty()) {
                        dataPropertySamples.put(propIri, values);
                    }
                }
            } catch (Exception e) {
                log.debug("采样数据属性值失败: propIri={}, error={}", propIri, e.getMessage());
            }
        }

        Map<String, Object> probeResult = new java.util.LinkedHashMap<>();
        probeResult.put("model", effectiveModelName);
        probeResult.put("totalClasses", classes.size());
        probeResult.put("totalPredicates", predicates.size());
        probeResult.put("businessPredicates", allBusinessPredicates);
        probeResult.put("classes", classes);
        probeResult.put("predicates", predicates);
        probeResult.put("objectPropertiesWithData", objPropsWithData);
        probeResult.put("objectPropertiesWithoutData", objPropsWithoutData);
        probeResult.put("dataPropertySamples", dataPropertySamples);

        log.info("探测结果: model={}, {} 个类, {} 个业务谓词(含Schema声明), 对象属性: {}有数据/{}无数据, 数据属性采样: {}个",
                effectiveModelName, classes.size(), allBusinessPredicates.size(),
                objPropsWithData.size(), objPropsWithoutData.size(), dataPropertySamples.size());
        return Result.success(probeResult);
    }

    // ===== 版本管理 =====

    @GetMapping("/versions")
    @Operation(summary = "获取所有本体列表（用于版本管理）")
    public Result<List<Map<String, Object>>> getAllOntologyVersions(
            @RequestParam(value = "name", required = false) String ontologyName) {
        List<Ontology> all = ontologyService.findAll();
        if (ontologyName != null && !ontologyName.isBlank()) {
            all = all.stream().filter(o -> ontologyName.equals(o.getName())).toList();
        }
        List<Map<String, Object>> versions = new ArrayList<>();
        // 按名称分组后取最新版本作为 current
        Map<String, Ontology> latestMap = new HashMap<>();
        for (Ontology o : all) {
            Ontology existing = latestMap.get(o.getName());
            if (existing == null || o.getVersion().compareTo(existing.getVersion()) > 0) {
                latestMap.put(o.getName(), o);
            }
        }
        for (Ontology o : all) {
            Map<String, Object> v = new HashMap<>();
            v.put("id", o.getId());
            v.put("version", o.getVersion());
            v.put("versionName", o.getVersionName());
            v.put("name", o.getName());
            v.put("description", o.getDescription());
            v.put("status", o.getStatus());
            v.put("classCount", o.getClassCount());
            v.put("propertyCount", o.getPropertyCount());
            v.put("ttlPath", o.getTtlPath());
            v.put("instantiated", o.getInstantiated());
            v.put("createdAt", o.getCreatedAt());
            v.put("updatedAt", o.getUpdatedAt());
            Ontology latest = latestMap.get(o.getName());
            v.put("current", latest != null && latest.getId().equals(o.getId()));
            versions.add(v);
        }
        // 按版本号降序排列
        versions.sort((a, b) -> {
            String va = (String) a.get("version");
            String vb = (String) b.get("version");
            return vb != null ? vb.compareTo(va) : -1;
        });
        return Result.success(versions);
    }

    @GetMapping("/{id}/versions")
    @Operation(summary = "获取指定本体的版本列表")
    public Result<List<Map<String, Object>>> getVersions(@PathVariable String id) {
        Ontology current = ontologyService.findById(id);
        String ontologyName = current != null ? current.getName() : "";
        List<Ontology> all = ontologyService.findAll().stream()
                .filter(o -> ontologyName.equals(o.getName()))
                .toList();
        List<Map<String, Object>> versions = new ArrayList<>();
        for (Ontology o : all) {
            Map<String, Object> v = new HashMap<>();
            v.put("id", o.getId());
            v.put("version", o.getVersion());
            v.put("versionName", o.getVersionName());
            v.put("name", o.getName());
            v.put("description", o.getDescription());
            v.put("status", o.getStatus());
            v.put("classCount", o.getClassCount());
            v.put("propertyCount", o.getPropertyCount());
            v.put("ttlPath", o.getTtlPath());
            v.put("instantiated", o.getInstantiated());
            v.put("createdAt", o.getCreatedAt());
            v.put("updatedAt", o.getUpdatedAt());
            v.put("current", o.getId().equals(current != null ? current.getId() : ""));
            versions.add(v);
        }
        versions.sort((a, b) -> {
            String va = (String) a.get("version");
            String vb = (String) b.get("version");
            return vb != null ? vb.compareTo(va) : -1;
        });
        return Result.success(versions);
    }

    @PostMapping("/save-version")
    @Operation(summary = "保存本体提取结果为新版本")
    public Result<Ontology> saveVersion(@RequestBody Map<String, Object> body) {
        try {
            return doSaveVersion(body);
        } catch (Exception e) {
            log.error("保存本体版本失败", e);
            String msg = e.getMessage();
            if (msg != null && msg.contains("tm_business_rule_type_check")) {
                return Result.error(500, "保存失败：业务规则类型不支持（数据库约束未包含SWRL类型），请联系管理员执行SQL修复");
            }
            return Result.error(500, "保存本体版本失败: " + (msg != null ? msg : e.getClass().getSimpleName()));
        }
    }

    @SuppressWarnings("unchecked")
    private Result<Ontology> doSaveVersion(Map<String, Object> body) throws Exception {
        String name = (String) body.get("name");
        String versionName = (String) body.get("versionName");
        String ttlContent = (String) body.get("ttlContent");
        if (ttlContent == null || ttlContent.isBlank()) {
            ttlContent = generateTtlFromExtraction(body);
        }
        // 将大模型生成的TTL中 Ontology 的 rdfs:label 和 owl:versionInfo 替换为对话框填写的本体模型名称和版本号名称
        if (name != null && !name.isBlank()) {
            ttlContent = ttlContent.replaceFirst(
                    "(rdfs:label\\s*\")([^\"]*)(\")",
                    "$1" + name.replace("\\", "\\\\").replace("\"", "\\\"") + "$3");
        }
        if (versionName != null && !versionName.isBlank()) {
            ttlContent = ttlContent.replaceFirst(
                    "(owl:versionInfo\\s*\")([^\"]*)(\")",
                    "$1" + versionName.replace("\\", "\\\\").replace("\"", "\\\"") + "$3");
        }
        ttlContent = cleanTtlContent(ttlContent);

        // 查找同名本体的最新版本号
        String nextVersion = "1.0.0";
        List<Ontology> existing = ontologyService.findAll().stream()
                .filter(o -> name != null && name.equals(o.getName()))
                .sorted((a, b) -> b.getVersion().compareTo(a.getVersion()))
                .toList();
        if (!existing.isEmpty()) {
            nextVersion = incrementVersion(existing.get(0).getVersion());
        }

        // 保存 TTL 文件
        String ttlDir = storageBaseDir + "/ttl";
        String ontologyId = java.util.UUID.randomUUID().toString();
        String ttlPath = ttlDir + "/" + ontologyId + ".ttl";
        try {
            Files.createDirectories(Paths.get(ttlDir));
            Files.writeString(Paths.get(ttlPath), ttlContent, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("TTL 文件写入失败: path={}, error={}", ttlPath, e.getMessage(), e);
            throw new RuntimeException("TTL 文件保存失败: " + e.getMessage(), e);
        }

        // 统计
        @SuppressWarnings("unchecked")
        List<Map<String, String>> classes = (List<Map<String, String>>) body.get("classes");
        @SuppressWarnings("unchecked")
        List<Map<String, String>> objProps = (List<Map<String, String>>) body.get("objectProperties");
        @SuppressWarnings("unchecked")
        List<Map<String, String>> dataProps = (List<Map<String, String>>) body.get("dataProperties");

        // 创建本体记录
        Ontology ontology = Ontology.builder()
                .name(name)
                .description((String) body.getOrDefault("description", ""))
                .versionName(versionName)
                .version(nextVersion)
                .classCount(classes != null ? classes.size() : 0)
                .propertyCount(((objProps != null ? objProps.size() : 0) + (dataProps != null ? dataProps.size() : 0)))
                .ttlPath(ttlPath)
                .status(Ontology.Status.draft)
                .build();
        Ontology saved = ontologyService.create(ontology);

        // 自动加载 TTL 到 TDB2 三元组存储，使其立即可查询
        try {
            reasoningService.loadTtlContent(ttlContent, saved.getId());
            saved.setInstantiated(true);
            ontologyService.update(saved.getId(), saved);
            log.info("本体保存并自动加载到TDB2: id={}, name={}", saved.getId(), name);
        } catch (Exception e) {
            log.warn("本体已保存但自动加载TDB2失败（不影响本体保存）: id={}, error={}", saved.getId(), e.getMessage());
        }

        // 创建对象类型
        if (classes != null) {
            for (Map<String, String> cls : classes) {
                ObjectType objType = new ObjectType();
                objType.setOntologyId(saved.getId());
                objType.setIri(cls.getOrDefault("iri", ""));
                objType.setLabel(cls.getOrDefault("label", ""));
                objType.setParentIri(cls.get("parentIri"));
                objType.setDescription(cls.get("description"));
                ontologyService.createObjectType(saved.getId(), objType);
            }
        }
        // 创建对象属性（关联类型）
        if (objProps != null) {
            for (Map<String, String> prop : objProps) {
                LinkType linkType = new LinkType();
                linkType.setOntologyId(saved.getId());
                linkType.setIri(prop.getOrDefault("iri", ""));
                linkType.setLabel(prop.getOrDefault("label", ""));
                linkType.setSourceType(prop.get("domain"));
                linkType.setTargetType(prop.get("range"));
                linkType.setDescription(prop.get("description"));
                ontologyService.createLinkType(saved.getId(), linkType);
            }
        }
        // 保存数据属性：按 domain 分组后写入对应 ObjectType 的 propertiesJson
        if (dataProps != null && !dataProps.isEmpty()) {
            Map<String, List<Map<String, String>>> propsByDomain = new LinkedHashMap<>();
            for (Map<String, String> prop : dataProps) {
                String domain = prop.getOrDefault("domain", "");
                propsByDomain.computeIfAbsent(domain, k -> new ArrayList<>()).add(prop);
            }
            List<ObjectType> objectTypes = ontologyService.findObjectTypes(saved.getId());
            for (ObjectType objType : objectTypes) {
                List<Map<String, String>> attachedProps = propsByDomain.get(objType.getIri());
                if (attachedProps != null && !attachedProps.isEmpty()) {
                    objType.setPropertiesJson(objectMapper.writeValueAsString(attachedProps));
                    ontologyService.updateObjectType(objType.getId(), objType);
                }
            }
        }
        // 保存业务规则
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rules = (List<Map<String, Object>>) body.get("rules");
        if (rules != null) {
            for (Map<String, Object> rule : rules) {
                String ruleName = rule.getOrDefault("name", "未命名规则").toString();
                String ruleType = rule.getOrDefault("type", "CONDITION").toString();
                // 如果规则有 swrlRule 字段，优先使用 SWRL 类型
                String swrlRule = rule.get("swrlRule") != null ? rule.get("swrlRule").toString() : null;
                if (swrlRule != null && !swrlRule.isBlank()) {
                    ruleType = "SWRL";
                }
                // 处理 involvedClasses 和 involvedDataProperties
                String involvedClasses = null;
                Object involvedClassesObj = rule.get("involvedClasses");
                if (involvedClassesObj != null) {
                    involvedClasses = involvedClassesObj instanceof String ? involvedClassesObj.toString() : objectMapper.writeValueAsString(involvedClassesObj);
                }
                String involvedDataProperties = null;
                Object involvedDataPropertiesObj = rule.get("involvedDataProperties");
                if (involvedDataPropertiesObj != null) {
                    involvedDataProperties = involvedDataPropertiesObj instanceof String ? involvedDataPropertiesObj.toString() : objectMapper.writeValueAsString(involvedDataPropertiesObj);
                }
                BusinessRule businessRule = BusinessRule.builder()
                        .ontologyId(saved.getId())
                        .name(ruleName)
                        .type(BusinessRule.RuleType.valueOf(ruleType.toUpperCase()))
                        .conditionJson(rule.get("condition") != null ? rule.get("condition").toString() : null)
                        .actionJson(rule.get("action") != null ? rule.get("action").toString() : null)
                        .swrlRule(swrlRule)
                        .involvedClasses(involvedClasses)
                        .involvedDataProperties(involvedDataProperties)
                        .source("自动提取")
                        .confidence(1.0)
                        .status(BusinessRule.RuleStatus.DRAFT)
                        .build();
                ruleService.create(businessRule);
            }
        }

        return Result.success(saved);
    }

    // ===== 内部方法 =====

    /**
     * 清洗 TTL 内容：移除 LLM 可能混入的 JSON 结构体和 markdown 代码块标记
     */
    private String cleanTtlContent(String ttl) {
        if (ttl == null || ttl.isBlank()) return ttl;
        // 移除 markdown 代码块标记
        ttl = ttl.replaceAll("```ttl\\s*", "").replaceAll("```\\s*$", "");
        // 移除 JSON 转义字符
        ttl = ttl.replace("\\\"", "\"").replace("\\n", "\n").replace("\\t", "\t").replace("\\\\", "\\");
        // 如果整个内容被包裹在 JSON 字符串引号内（如前端的 raw_text 降级），尝试提取纯 TTL
        if (ttl.startsWith("\"") && ttl.endsWith("\"") && !ttl.contains("@prefix")) {
            ttl = ttl.substring(1, ttl.length() - 1);
            ttl = ttl.replace("\\\"", "\"").replace("\\n", "\n");
        }
        return ttl.trim();
    }

    /** 从 URI 中提取本地名称（# 或 / 后面的部分） */
    private String extractLocalName(String uri) {
        if (uri == null) return "";
        int hashIdx = uri.lastIndexOf('#');
        int slashIdx = uri.lastIndexOf('/');
        int sep = Math.max(hashIdx, slashIdx);
        return sep >= 0 && sep < uri.length() - 1 ? uri.substring(sep + 1) : uri;
    }

    /** 获取 Jena Model 中某个资源指定属性的字符串值 */
    private String getStringValue(Model model, org.apache.jena.rdf.model.Resource res, String propUri) {
        org.apache.jena.rdf.model.Statement stmt = res.getProperty(model.getProperty(propUri));
        if (stmt != null && stmt.getObject().isLiteral()) {
            return stmt.getObject().asLiteral().getString();
        }
        return null;
    }

    /**
     * 更新 TTL 中 owl:Ontology 声明块的 rdfs:label 和 owl:versionInfo。
     * 仅在 Ontology 声明块（a owl:Ontology ... .）范围内操作，其他地方不做任何修改。
     */
    private String updateTtlLabelAndVersion(String ttl, String label, String versionInfo) {
        if (ttl == null || ttl.isBlank()) return ttl;

        String safeLabel = (label != null && !label.isBlank()) ? label.replace("\"", "\\\"") : null;
        String safeVersion = (versionInfo != null && !versionInfo.isBlank()) ? versionInfo.replace("\"", "\\\"") : null;
        if (safeLabel == null && safeVersion == null) return ttl;

        String[] lines = ttl.split("\n", -1);

        // 第一步：找到 owl:Ontology 声明行
        int ontStart = -1;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.matches(".*\\ba\\s+(?:owl:)?Ontology\\b.*") || t.matches(".*rdf:type\\s+(?:owl:)?Ontology\\b.*")) {
                ontStart = i;
                break;
            }
        }
        if (ontStart < 0) return ttl;

        // 第二步：找到 Ontology 块的终止行（第一个以 '.' 结尾的行）
        int ontEnd = -1;
        for (int i = ontStart; i < lines.length; i++) {
            if (lines[i].trim().endsWith(".")) {
                ontEnd = i;
                break;
            }
        }
        if (ontEnd < 0) return ttl;

        // 第三步：在 Ontology 块内部（含终止行），用正则就地替换属性值
        boolean labelReplaced = (safeLabel == null);
        boolean versionReplaced = (safeVersion == null);
        for (int i = ontStart + 1; i <= ontEnd; i++) {
            if (!labelReplaced && lines[i].contains("rdfs:label")) {
                lines[i] = lines[i].replaceFirst("(rdfs:label\\s*\")[^\"]*(\")", "$1" + safeLabel + "$2");
                labelReplaced = true;
            }
            if (!versionReplaced && lines[i].contains("owl:versionInfo")) {
                lines[i] = lines[i].replaceFirst("(owl:versionInfo\\s*\")[^\"]*(\")", "$1" + safeVersion + "$2");
                versionReplaced = true;
            }
        }

        // 第四步：如果原始块中没有找到对应属性，则在终止行前插入新行
        if (!labelReplaced || !versionReplaced) {
            java.util.List<String> result = new java.util.ArrayList<>();
            for (int i = 0; i < lines.length; i++) {
                if (i == ontEnd) {
                    if (!labelReplaced) result.add("    rdfs:label \"" + safeLabel + "\" ;");
                    if (!versionReplaced) result.add("    owl:versionInfo \"" + safeVersion + "\" ;");
                }
                result.add(lines[i]);
            }
            return String.join("\n", result);
        }

        return String.join("\n", lines);
    }

    private String incrementVersion(String version) {
        try {
            String[] parts = version.split("\\.");
            int major = parts.length > 0 ? Integer.parseInt(parts[0]) : 1;
            int minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            int patch = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
            return major + "." + minor + "." + (patch + 1);
        } catch (Exception e) {
            return version + ".1";
        }
    }

    // ===== 原有内部方法 =====

    private Map<String, Object> callAgentForExtraction(String markdown, String filename, String providerId, String modelId, String systemPrompt) {
        // 调用 Python Agent 服务进行 LLM 提取
        try {
            java.net.http.HttpClient client = SHARED_HTTP_CLIENT;

            Map<String, String> requestBody = new HashMap<>();
            requestBody.put("markdown", markdown);
            requestBody.put("filename", filename != null ? filename : "");
            if (providerId != null && !providerId.isBlank()) {
                requestBody.put("provider_id", providerId);
            }
            if (modelId != null && !modelId.isBlank()) {
                requestBody.put("model_id", modelId);
            }
            if (systemPrompt != null && !systemPrompt.isBlank()) {
                requestBody.put("system_prompt", systemPrompt);
            }
            String jsonBody = objectMapper.writeValueAsString(requestBody);

            java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create(agentServiceUrl + "/agent/extract-ontology"))
                    .header("Content-Type", "application/json")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(jsonBody))
                    .timeout(java.time.Duration.ofSeconds(120))
                    .build();

            java.net.http.HttpResponse<String> response = client.send(request,
                    java.net.http.HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                @SuppressWarnings("unchecked")
                Map<String, Object> result = objectMapper.readValue(response.body(), Map.class);
                return result;
            }
            throw new RuntimeException("Agent 返回状态码: " + response.statusCode());
        } catch (Exception e) {
            throw new RuntimeException("Agent 调用异常: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> localRuleExtraction(String markdown) {
        // 本地简易提取：基于 Markdown 标题和列表结构
        List<Map<String, String>> classes = new ArrayList<>();
        List<Map<String, String>> objProps = new ArrayList<>();
        List<Map<String, String>> dataProps = new ArrayList<>();

        String[] lines = markdown.split("\\n");
        String currentClass = null;
        String classIriPrefix = "http://ontomind.org/ontology/";
        String vocabIriPrefix = "http://ontomind.org/ontology/";

        for (String line : lines) {
            line = line.trim();
            // # 标题作为类
            if (line.startsWith("## ") || line.startsWith("# ")) {
                String label = line.replaceFirst("^#+\\s*", "").trim();
                if (!label.isEmpty()) {
                    currentClass = label;
                    String iri = classIriPrefix + label.replaceAll("[\\s/]+", "_").toLowerCase();
                    classes.add(Map.of("iri", iri, "label", label, "description", "从 Markdown 提取"));
                }
            }
            // - 列表项作为属性
            if (line.startsWith("- ") && currentClass != null) {
                String propLabel = line.substring(2).trim().replaceAll("[:：]$", "").trim();
                if (!propLabel.isEmpty()) {
                    String propIri = vocabIriPrefix + propLabel.replaceAll("[\\s/]+", "_").toLowerCase();
                    Map<String, String> prop = new HashMap<>();
                    prop.put("iri", propIri);
                    prop.put("label", propLabel);
                    prop.put("domain", classIriPrefix + currentClass.replaceAll("[\\s/]+", "_").toLowerCase());
                    objProps.add(prop);
                }
            }
        }

        if (classes.isEmpty()) {
            classes.add(Map.of("iri", classIriPrefix + "default_class", "label", "默认类", "description", "未能从 Markdown 中提取到类定义"));
        }

        String ttlContent = generateTtlFromExtraction(Map.of(
                "classes", classes, "objectProperties", objProps, "dataProperties", dataProps));

        Map<String, Object> result = new HashMap<>();
        result.put("name", "Markdown 提取本体");
        result.put("description", "从 Markdown 文档自动提取的本体模型（本地规则提取）");
        result.put("classes", classes);
        result.put("objectProperties", objProps);
        result.put("dataProperties", dataProps);
        result.put("rules", List.of());
        result.put("ttlContent", ttlContent);
        return result;
    }

    @SuppressWarnings("unchecked")
    private String generateTtlFromExtraction(Map<String, Object> data) {
        StringBuilder ttl = new StringBuilder();
        ttl.append("@prefix : <http://ontomind.org/ontology#> .\n");
        ttl.append("@prefix prop: <http://ontomind.org/ontology#> .\n");
        ttl.append("@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n");
        ttl.append("@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n");
        ttl.append("@prefix owl: <http://www.w3.org/2002/07/owl#> .\n");
        ttl.append("@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n");
        ttl.append("@prefix swrl: <http://www.w3.org/2003/11/swrl#> .\n");
        ttl.append("@prefix swrlb: <http://www.w3.org/2003/11/swrlb#> .\n\n");
        String ontologyLabel = (String) data.getOrDefault("name", "OntoMind 提取本体");
        String ontologyVersion = (String) data.getOrDefault("versionName", "1.0");
        ttl.append(":Ontology a owl:Ontology ;\n");
        ttl.append("    rdfs:label \"").append(ontologyLabel).append("\" ;\n");
        ttl.append("    owl:versionInfo \"").append(ontologyVersion).append("\" .\n\n");

        List<Map<String, String>> classes = (List<Map<String, String>>) data.get("classes");
        if (classes != null) {
            for (Map<String, String> cls : classes) {
                String iri = cls.getOrDefault("iri", "")
                        .replace("http://data2ontology.local/ontology/", ":")
                        .replace("http://ontomind.org/ontology/", ":");
                String label = cls.getOrDefault("label", "");
                String parent = cls.get("parentIri");
                ttl.append(iri).append(" a owl:Class ;\n");
                ttl.append("    rdfs:label \"").append(label).append("\"");
                if (parent != null && !parent.isBlank()) {
                    String parentShort = parent
                            .replace("http://data2ontology.local/ontology/", ":")
                            .replace("http://ontomind.org/ontology/", ":");
                    ttl.append(" ;\n    rdfs:subClassOf ").append(parentShort);
                }
                ttl.append(" .\n\n");
            }
        }

        List<Map<String, String>> objProps = (List<Map<String, String>>) data.get("objectProperties");
        if (objProps != null) {
            for (Map<String, String> prop : objProps) {
                String iri = prop.getOrDefault("iri", "")
                        .replace("http://data2ontology.local/vocab/", "prop:")
                        .replace("http://ontomind.org/ontology/", "prop:")
                        .replace("http://data2ontology.local/ontology/", "prop:");
                String label = prop.getOrDefault("label", "");
                String domain = prop.get("domain");
                String range = prop.get("range");
                ttl.append(iri).append(" a owl:ObjectProperty ;\n");
                ttl.append("    rdfs:label \"").append(label).append("\"");
                if (domain != null && !domain.isBlank()) {
                    ttl.append(" ;\n    rdfs:domain ")
                            .append(domain.replace("http://data2ontology.local/ontology/", ":")
                                    .replace("http://ontomind.org/ontology/", ":"));
                }
                if (range != null && !range.isBlank()) {
                    ttl.append(" ;\n    rdfs:range ")
                            .append(range.replace("http://data2ontology.local/ontology/", ":")
                                    .replace("http://ontomind.org/ontology/", ":"));
                }
                ttl.append(" .\n\n");
            }
        }

        List<Map<String, String>> dataProps = (List<Map<String, String>>) data.get("dataProperties");
        if (dataProps != null) {
            for (Map<String, String> prop : dataProps) {
                String iri = prop.getOrDefault("iri", "")
                        .replace("http://data2ontology.local/vocab/", "prop:")
                        .replace("http://ontomind.org/ontology/", "prop:")
                        .replace("http://data2ontology.local/ontology/", "prop:");
                String label = prop.getOrDefault("label", "");
                String domain = prop.get("domain");
                String range = prop.get("range");
                ttl.append(iri).append(" a owl:DatatypeProperty ;\n");
                ttl.append("    rdfs:label \"").append(label).append("\"");
                if (domain != null && !domain.isBlank()) {
                    ttl.append(" ;\n    rdfs:domain ")
                            .append(domain.replace("http://data2ontology.local/ontology/", ":")
                                    .replace("http://ontomind.org/ontology/", ":"));
                }
                if (range != null && !range.isBlank()) {
                    ttl.append(" ;\n    rdfs:range ").append(range);
                } else {
                    ttl.append(" ;\n    rdfs:range xsd:string");
                }
                ttl.append(" .\n\n");
            }
        }

        // 生成 SWRL 规则（完整的 RDF swrl:Imp 声明）
        List<Map<String, Object>> rules = (List<Map<String, Object>>) data.get("rules");
        if (rules != null && !rules.isEmpty()) {
            ttl.append("# ===== SWRL 规则 =====\n\n");
            int ruleIndex = 1;
            for (Map<String, Object> rule : rules) {
                String swrlRule = rule.get("swrlRule") != null ? rule.get("swrlRule").toString() : "";
                String ruleName = rule.get("name") != null ? rule.get("name").toString() : "Rule" + ruleIndex;
                if (!swrlRule.isBlank()) {
                    ttl.append(generateSwrlImp(ruleName, swrlRule, rule, ruleIndex));
                }
                ruleIndex++;
            }
        }

        return ttl.toString();
    }

    /**
     * 将 SWRL 规则文本表达式解析为完整的 RDF swrl:Imp 声明
     *
     * 支持解析格式示例：
     *   Product(?x) ∧ hasCategory(?x, ?y) → RestrictedProduct(?x)
     *   Person(?p) ∧ hasAge(?p, ?age) ∧ swrlb:greaterThan(?age, 18) → Adult(?p)
     *
     * @param ruleName 规则名称
     * @param swrlRule SWRL 规则文本表达式
     * @param ruleData 规则完整数据（含 involvedClasses, involvedDataProperties 等）
     * @param ruleIndex 规则序号
     * @return TTL 格式的 swrl:Imp 声明
     */
    @SuppressWarnings("unchecked")
    private String generateSwrlImp(String ruleName, String swrlRule, Map<String, Object> ruleData, int ruleIndex) {
        StringBuilder sb = new StringBuilder();

        // 规则 IRI
        String ruleIri = ":SWRLRule_" + ruleIndex;
        sb.append("### ").append(ruleName).append("\n");
        sb.append(ruleIri).append(" a swrl:Imp ;\n");
        sb.append("    rdfs:label \"").append(escapeTurtle(ruleName)).append("\" ;\n");

        // 解析规则文本中的 involvedClasses 用于补充 swrl:classPredicate
        Set<String> classIris = new java.util.LinkedHashSet<>();
        Object involvedClassesObj = ruleData.get("involvedClasses");
        if (involvedClassesObj instanceof List) {
            for (Object cls : (List<?>) involvedClassesObj) {
                String clsIri = cls.toString().trim()
                        .replace("http://data2ontology.local/ontology/", ":")
                        .replace("http://ontomind.org/ontology/", ":");
                if (!clsIri.isBlank()) {
                    classIris.add(clsIri);
                }
            }
        } else if (involvedClassesObj instanceof String) {
            try {
                List<String> clsList = objectMapper.readValue((String) involvedClassesObj, List.class);
                for (String cls : clsList) {
                    String clsIri = cls.trim()
                            .replace("http://data2ontology.local/ontology/", ":")
                            .replace("http://ontomind.org/ontology/", ":");
                    if (!clsIri.isBlank()) {
                        classIris.add(clsIri);
                    }
                }
            } catch (Exception ignored) {}
        }

        // 解析 involvedDataProperties
        Set<String> dataPropIris = new java.util.LinkedHashSet<>();
        Object involvedDataPropsObj = ruleData.get("involvedDataProperties");
        if (involvedDataPropsObj instanceof List) {
            for (Object prop : (List<?>) involvedDataPropsObj) {
                String propIri = prop.toString().trim()
                        .replace("http://data2ontology.local/vocab/", "prop:")
                        .replace("http://data2ontology.local/ontology/", "prop:")
                        .replace("http://ontomind.org/ontology/", "prop:");
                if (!propIri.isBlank()) {
                    dataPropIris.add(propIri);
                }
            }
        } else if (involvedDataPropsObj instanceof String) {
            try {
                List<String> propList = objectMapper.readValue((String) involvedDataPropsObj, List.class);
                for (String prop : propList) {
                    String propIri = prop.trim()
                            .replace("http://data2ontology.local/vocab/", "prop:")
                            .replace("http://data2ontology.local/ontology/", "prop:")
                            .replace("http://ontomind.org/ontology/", "prop:");
                    if (!propIri.isBlank()) {
                        dataPropIris.add(propIri);
                    }
                }
            } catch (Exception ignored) {}
        }

        // 从规则文本中提取类和属性（补充 involvedClasses 未覆盖的情况）
        extractClassesAndPropertiesFromRuleText(swrlRule, classIris, dataPropIris);

        // 解析 body 和 head
        String[] parts = swrlRule.split("->|→|=>");
        String bodyText = parts.length > 0 ? parts[0].trim() : "";
        String headText = parts.length > 1 ? parts[1].trim() : "";

        List<String> bodyAtoms = parseSwrlAtoms(bodyText);
        List<String> headAtoms = parseSwrlAtoms(headText);

        // 生成 swrl:body (RDF List)
        if (!bodyAtoms.isEmpty()) {
            sb.append("    swrl:body ").append(buildRdfList(bodyAtoms, ruleIndex, "body")).append(" ;\n");
        }

        // 生成 swrl:head (RDF List)
        if (!headAtoms.isEmpty()) {
            sb.append("    swrl:head ").append(buildRdfList(headAtoms, ruleIndex, "head")).append(" ;\n");
        }

        // 如果有类关联，生成 swrl:classPredicate 声明
        if (!classIris.isEmpty()) {
            sb.append("    # 涉及的类:\n");
            for (String clsIri : classIris) {
                sb.append("    #   ").append(clsIri).append("\n");
            }
        }

        // 保留原始表达式作为注释
        sb.append("    rdfs:comment \"").append(escapeTurtle(swrlRule)).append("\" .\n");

        // 生成具体的原子节点
        int atomCounter = 0;
        for (String atom : bodyAtoms) {
            sb.append(generateAtomTriple(ruleIndex, "body", atomCounter++, atom, classIris, dataPropIris));
        }
        for (String atom : headAtoms) {
            sb.append(generateAtomTriple(ruleIndex, "head", atomCounter++, atom, classIris, dataPropIris));
        }

        sb.append("\n");
        return sb.toString();
    }

    /**
     * 从 SWRL 规则文本中提取涉及的类名和属性名
     */
    private void extractClassesAndPropertiesFromRuleText(String swrlRule, Set<String> classIris, Set<String> dataPropIris) {
        // 匹配模式: ClassName(?var) 或 ClassName(?var1, ?var2)
        java.util.regex.Pattern classPattern = java.util.regex.Pattern.compile("\\b([A-Z][a-zA-Z0-9_]*)\\s*\\(");
        java.util.regex.Matcher classMatcher = classPattern.matcher(swrlRule);
        while (classMatcher.find()) {
            String clsName = classMatcher.group(1);
            // 过滤内置 SWRL 内置谓词
            if (!clsName.equals("swrlb") && !clsName.equals("swrl")) {
                classIris.add(":" + clsName);
            }
        }

        // 匹配模式: lowercaseName(?var, ...)  —— 看起来像属性
        java.util.regex.Pattern propPattern = java.util.regex.Pattern.compile("\\b([a-z][a-zA-Z0-9_]*)\\s*\\([^)]+\\)");
        java.util.regex.Matcher propMatcher = propPattern.matcher(swrlRule);
        while (propMatcher.find()) {
            String propName = propMatcher.group(1);
            // 过滤掉变量名等干扰项（只保留含有两个及以上参数的调用）
            String args = propMatcher.group().substring(propMatcher.group().indexOf('(') + 1, propMatcher.group().lastIndexOf(')'));
            long argCount = args.chars().filter(c -> c == '?').count();
            if (argCount >= 2 && !propName.equals("swrlb")) {
                dataPropIris.add("prop:" + propName);
            }
        }
    }

    /**
     * 解析 SWRL 规则半部（body 或 head）中的原子
     */
    private List<String> parseSwrlAtoms(String part) {
        List<String> atoms = new java.util.ArrayList<>();
        if (part.isBlank()) return atoms;

        // 支持 ∧, &, , 分隔
        String[] tokens = part.split("\\s*[∧&]\\s*|,\\s+(?=[A-Z])");
        for (String token : tokens) {
            String trimmed = token.trim();
            if (!trimmed.isBlank() && trimmed.contains("(") && trimmed.contains(")")) {
                atoms.add(trimmed);
            }
        }
        return atoms;
    }

    /**
     * 构建 RDF List 的 Turtle 表示
     * 例如: ( :Atom1 :Atom2 :Atom3 )
     */
    private String buildRdfList(List<String> atoms, int ruleIndex, String side) {
        if (atoms.isEmpty()) return "rdf:nil";
        StringBuilder list = new StringBuilder("(");
        for (int i = 0; i < atoms.size(); i++) {
            if (i > 0) list.append(" ");
            list.append(":Atom_").append(ruleIndex).append("_").append(side).append(i);
        }
        list.append(")");
        return list.toString();
    }

    /**
     * 生成单个 SWRL 原子的三元组声明
     */
    private String generateAtomTriple(int ruleIndex, String side, int atomIndex, String atomText,
                                       Set<String> classIris, Set<String> dataPropIris) {
        StringBuilder sb = new StringBuilder();
        String atomIri = ":Atom_" + ruleIndex + "_" + side + atomIndex;

        // 解析原子: Name(?arg1, ?arg2, ...)
        java.util.regex.Pattern atomPattern = java.util.regex.Pattern.compile("^(\\w+)\\s*\\(([^)]*)\\)");
        java.util.regex.Matcher matcher = atomPattern.matcher(atomText.trim());
        if (!matcher.find()) {
            return "";
        }

        String predicateName = matcher.group(1);
        String argsStr = matcher.group(2).trim();
        String[] args = argsStr.split("\\s*,\\s*");

        boolean isBuiltin = predicateName.equals("swrlb");

        if (isBuiltin) {
            // swrlb 内置函数
            sb.append(atomIri).append(" a swrl:BuiltinAtom ;\n");
            sb.append("    swrl:builtin swrlb:").append(extractSwrlbFunction(argsStr)).append(" ;\n");
            sb.append("    swrl:arguments ");
            sb.append(buildRdfListForArgs(args, ruleIndex, side, atomIndex));
            sb.append(" .\n\n");

            // 生成参数声明
            for (int i = 0; i < args.length; i++) {
                String arg = args[i].trim();
                String argIri = ":Arg_" + ruleIndex + "_" + side + atomIndex + "_" + i;
                sb.append(argIri).append(" a ");
                if (arg.startsWith("?")) {
                    sb.append("swrl:Variable ;\n    swrl:variableIRI ").append(arg.substring(1)).append(" .\n");
                } else {
                    // 字面量
                    try {
                        Double.parseDouble(arg);
                        sb.append("swrl:DatavaluedAtom ;\n    swrl:argument2 \"").append(escapeTurtle(arg)).append("\"^^xsd:decimal .\n");
                    } catch (NumberFormatException e) {
                        sb.append("swrl:DatavaluedAtom ;\n    swrl:argument2 \"").append(escapeTurtle(arg)).append("\"^^xsd:string .\n");
                    }
                }
            }
            sb.append("\n");
        } else {
            // 判断是类原子(ClassAtom)还是属性原子(PropertyAtom)
            boolean isClassAtom = predicateName.matches("[A-Z].*") && (args.length == 1 || args.length == 2);
            String shortName = ":" + predicateName;

            if (isClassAtom) {
                // 类原子: ClassName(?x) -> ClassAtom
                sb.append(atomIri).append(" a swrl:ClassAtom ;\n");
                sb.append("    swrl:classPredicate ").append(shortName).append(" ;\n");
                sb.append("    swrl:argument1 :Var_").append(safeVarName(args[0])).append(" .\n\n");
                // 变量声明
                sb.append(":Var_").append(safeVarName(args[0])).append(" a swrl:Variable .\n\n");
            } else {
                // 属性原子: hasX(?x, ?y) -> IndividualPropertyAtom 或 DatavaluedPropertyAtom
                boolean isObjectProp = classIris.stream().anyMatch(c -> c.equalsIgnoreCase(shortName));
                boolean isDatavalued = false;
                // 判断是否为数据属性（参数看起来是字面量或只有一个参数是变量）
                if (args.length >= 2) {
                    for (int i = 1; i < args.length; i++) {
                        if (!args[i].trim().startsWith("?")) {
                            isDatavalued = true;
                            break;
                        }
                    }
                }

                if (isDatavalued || !isObjectProp) {
                    // 优先判断是否在 dataPropIris 中
                    String propIri = "prop:" + predicateName;
                    if (dataPropIris.stream().anyMatch(p -> p.equalsIgnoreCase(propIri) || p.endsWith(":" + predicateName))) {
                        sb.append(atomIri).append(" a swrl:DatavaluedPropertyAtom ;\n");
                        sb.append("    swrl:propertyPredicate ").append(propIri).append(" ;\n");
                        if (args.length >= 1) {
                            sb.append("    swrl:argument1 :Var_").append(safeVarName(args[0])).append(" ;\n");
                        }
                        if (args.length >= 2) {
                            String arg2 = args[1].trim();
                            if (arg2.startsWith("?")) {
                                sb.append("    swrl:argument2 :Var_").append(safeVarName(arg2)).append(" .\n\n");
                                sb.append(":Var_").append(safeVarName(arg2)).append(" a swrl:Variable .\n\n");
                            } else {
                                sb.append("    swrl:argument2 \"").append(escapeTurtle(arg2)).append("\"^^xsd:string .\n\n");
                            }
                        } else {
                            sb.append("    swrl:argument2 \"\" .\n\n");
                        }
                        if (args.length >= 1) {
                            sb.append(":Var_").append(safeVarName(args[0])).append(" a swrl:Variable .\n\n");
                        }
                    } else {
                        // 对象属性原子
                        sb.append(atomIri).append(" a swrl:IndividualPropertyAtom ;\n");
                        sb.append("    swrl:propertyPredicate ").append("prop:" + predicateName).append(" ;\n");
                        if (args.length >= 1) {
                            sb.append("    swrl:argument1 :Var_").append(safeVarName(args[0])).append(" ;\n");
                        }
                        if (args.length >= 2) {
                            sb.append("    swrl:argument2 :Var_").append(safeVarName(args[1])).append(" .\n\n");
                            sb.append(":Var_").append(safeVarName(args[1])).append(" a swrl:Variable .\n\n");
                        } else {
                            sb.append("    swrl:argument2 rdf:nil .\n\n");
                        }
                        if (args.length >= 1) {
                            sb.append(":Var_").append(safeVarName(args[0])).append(" a swrl:Variable .\n\n");
                        }
                    }
                } else {
                    // 对象属性原子
                    sb.append(atomIri).append(" a swrl:IndividualPropertyAtom ;\n");
                    sb.append("    swrl:propertyPredicate ").append("prop:" + predicateName).append(" ;\n");
                    if (args.length >= 1) {
                        sb.append("    swrl:argument1 :Var_").append(safeVarName(args[0])).append(" ;\n");
                    }
                    if (args.length >= 2) {
                        sb.append("    swrl:argument2 :Var_").append(safeVarName(args[1])).append(" .\n\n");
                        sb.append(":Var_").append(safeVarName(args[1])).append(" a swrl:Variable .\n\n");
                    } else {
                        sb.append("    swrl:argument2 rdf:nil .\n\n");
                    }
                    if (args.length >= 1) {
                        sb.append(":Var_").append(safeVarName(args[0])).append(" a swrl:Variable .\n\n");
                    }
                }
            }
        }

        return sb.toString();
    }

    /**
     * 从参数列表中提取 swrlb 函数名
     */
    private String extractSwrlbFunction(String argsStr) {
        // swrlb:greaterThan(?age, 18) 中提取 greaterThan
        // 不含 "(" 的情况下直接返回第一个词
        int parenIdx = argsStr.indexOf('(');
        if (parenIdx > 0) {
            return argsStr.substring(0, parenIdx).trim();
        }
        return "compare";
    }

    /**
     * 为 swrl:BuiltinAtom 构建参数 RDF List
     */
    private String buildRdfListForArgs(String[] args, int ruleIndex, String side, int atomIndex) {
        StringBuilder list = new StringBuilder("(");
        for (int i = 0; i < args.length; i++) {
            if (i > 0) list.append(" ");
            String arg = args[i].trim();
            if (arg.startsWith("?")) {
                list.append(":Var_").append(safeVarName(arg));
            } else {
                list.append(":Arg_").append(ruleIndex).append("_").append(side).append(atomIndex).append("_").append(i);
            }
        }
        list.append(")");
        return list.toString();
    }

    /**
     * 安全的变量名（去掉 ? 前缀）
     */
    private String safeVarName(String var) {
        if (var.startsWith("?")) {
            var = var.substring(1);
        }
        return var;
    }

    /**
     * 转义 Turtle 字符串中的特殊字符
     */
    private String escapeTurtle(String str) {
        if (str == null) return "";
        return str.replace("\\", "\\\\")
                  .replace("\"", "\\\"")
                  .replace("\n", "\\n")
                  .replace("\r", "\\r")
                  .replace("\t", "\\t");
    }

    @PostMapping("/{id}/regenerate-ttl")
    @Operation(summary = "增量更新 TTL 文件", description = "基于数据库精修数据，在原始 TTL 文件上增量更新，保留原始格式、顺序和注释")
    public Result<Void> regenerateTtl(@PathVariable String id) {
        try {
            Ontology ontology = ontologyService.findById(id);
            List<ObjectType> objectTypes = ontologyService.findObjectTypes(id);
            List<LinkType> linkTypes = ontologyService.findLinkTypes(id);

            // 构建 TTL 文件路径
            Path ttlPath;
            if (ontology.getTtlPath() != null && !ontology.getTtlPath().isBlank()) {
                ttlPath = Paths.get(ontology.getTtlPath());
            } else {
                ttlPath = Paths.get(storageBaseDir, "ttl", id + ".ttl");
                ontology.setTtlPath(ttlPath.toString());
                ontologyService.update(id, ontology);
            }

            String ttlContent;
            if (Files.exists(ttlPath)) {
                // 已有 TTL 文件：读取并在原始内容上增量更新
                ttlContent = new String(Files.readAllBytes(ttlPath), StandardCharsets.UTF_8);
                ttlContent = mergeTtlIncremental(ttlContent, ontology, objectTypes, linkTypes);
            } else {
                // 无 TTL 文件：从数据库数据全新生成
                ttlContent = buildTtlFromScratch(ontology, objectTypes, linkTypes);
            }

            Files.createDirectories(ttlPath.getParent());
            Files.writeString(ttlPath, ttlContent, StandardCharsets.UTF_8);

            log.info("TTL 文件增量更新成功: {} ({} 个类, {} 个对象属性, {} bytes)",
                    id, objectTypes.size(), linkTypes.size(), ttlContent.length());
            return Result.success();
        } catch (Exception e) {
            log.error("增量更新 TTL 失败: id={}, error={}", id, e.getMessage(), e);
            return Result.error("增量更新 TTL 失败: " + e.getMessage());
        }
    }

    /**
     * 在原始 TTL 内容上增量合并数据库精修数据，保留原始格式、顺序和注释
     */
    private String mergeTtlIncremental(String originalTtl, Ontology ontology,
                                         List<ObjectType> objectTypes, List<LinkType> linkTypes) {
        // 解析原始 TTL，按区块分割
        List<String> originalLines = new ArrayList<>(java.util.Arrays.asList(originalTtl.split("\\n", -1)));

        // 用 Jena 解析获取完整的前缀映射
        java.util.Map<String, String> prefixMap = new java.util.LinkedHashMap<>();
        try {
            Model model = ModelFactory.createDefaultModel();
            model.read(new java.io.ByteArrayInputStream(originalTtl.getBytes(StandardCharsets.UTF_8)), null, "TURTLE");
            prefixMap.putAll(model.getNsPrefixMap());
        } catch (Exception e) {
            log.warn("Jena 解析原始 TTL 失败，回退到手动提取前缀: {}", e.getMessage());
            prefixMap = extractPrefixesManually(originalLines);
        }
        // 确保基础前缀存在
        prefixMap.putIfAbsent("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        prefixMap.putIfAbsent("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
        prefixMap.putIfAbsent("owl", "http://www.w3.org/2002/07/owl#");
        prefixMap.putIfAbsent("xsd", "http://www.w3.org/2001/XMLSchema#");

        // 从数据库中构建当前状态的 IRI 集合
        java.util.Set<String> dbClassIris = new java.util.LinkedHashSet<>();
        java.util.Map<String, ObjectType> dbClassMap = new java.util.LinkedHashMap<>();
        for (ObjectType obj : objectTypes) {
            if (obj.getIri() != null && !obj.getIri().isBlank()) {
                dbClassIris.add(obj.getIri());
                dbClassMap.put(obj.getIri(), obj);
            }
        }
        java.util.Set<String> dbObjPropIris = new java.util.LinkedHashSet<>();
        java.util.Map<String, LinkType> dbObjPropMap = new java.util.LinkedHashMap<>();
        for (LinkType link : linkTypes) {
            if (link.getIri() != null && !link.getIri().isBlank()) {
                dbObjPropIris.add(link.getIri());
                dbObjPropMap.put(link.getIri(), link);
            }
        }

        // 从原始 TTL 文本中识别已存在的 DatatypeProperty（从数据库中仅收集 propertiesJson 中的）
        java.util.Set<String> dbDataPropIris = new java.util.LinkedHashSet<>();
        java.util.Map<String, java.util.Map<String, String>> dbDataPropMap = new java.util.LinkedHashMap<>();
        for (ObjectType obj : objectTypes) {
            if (obj.getPropertiesJson() != null && !obj.getPropertiesJson().isBlank()) {
                try {
                    java.util.List<java.util.Map<String, String>> dataProps =
                            objectMapper.readValue(obj.getPropertiesJson(), java.util.List.class);
                    for (java.util.Map<String, String> prop : dataProps) {
                        String propIri = prop.getOrDefault("iri", "");
                        if (!propIri.isBlank()) {
                            dbDataPropIris.add(propIri);
                            dbDataPropMap.put(propIri, prop);
                        }
                    }
                } catch (Exception ignored) {}
            }
        }

        // ===== 解析原始 TTL 文本中的实体及其所在行 =====
        java.util.Map<String, Integer> originalClassLines = new java.util.LinkedHashMap<>();  // IRI -> 起始行号
        java.util.Map<String, Integer> originalObjPropLines = new java.util.LinkedHashMap<>();
        java.util.Map<String, Integer> originalDataPropLines = new java.util.LinkedHashMap<>();
        int classSectionStart = -1, objPropSectionStart = -1, dataPropSectionStart = -1;

        for (int i = 0; i < originalLines.size(); i++) {
            String line = originalLines.get(i).trim();
            if (line.contains("owl:Class") && !line.startsWith("#") && !line.startsWith("@prefix")) {
                // 从这行提取 IRI
                String iri = extractSubjectIri(line, prefixMap);
                if (iri != null) {
                    originalClassLines.put(iri, i);
                }
            }
            if (line.contains("owl:ObjectProperty") && !line.startsWith("#") && !line.startsWith("@prefix")) {
                String iri = extractSubjectIri(line, prefixMap);
                if (iri != null) {
                    originalObjPropLines.put(iri, i);
                }
            }
            if (line.contains("owl:DatatypeProperty") && !line.startsWith("#") && !line.startsWith("@prefix")) {
                String iri = extractSubjectIri(line, prefixMap);
                if (iri != null) {
                    originalDataPropLines.put(iri, i);
                }
            }
            // 识别区块标记
            if (line.contains("# ===== 类定义 =====") || line.contains("# ===== 类定义 =====")) {
                classSectionStart = i;
            }
            if (line.contains("# ===== 对象属性")) {
                objPropSectionStart = i;
            }
            if (line.contains("# ===== 数据属性")) {
                dataPropSectionStart = i;
            }
        }

        // ===== 增量合并 =====
        // 将一个三元组块（以 "." 结尾）序列化为 TTL 行
        // 策略：逐行处理原始 TTL，对每个实体块判断是否需要更新、删除或保留

        // 收集需要新增的类/属性（在数据库中存在但原始 TTL 中不存在）
        java.util.Set<String> newClassIris = new java.util.LinkedHashSet<>(dbClassIris);
        newClassIris.removeAll(originalClassLines.keySet());

        java.util.Set<String> newObjPropIris = new java.util.LinkedHashSet<>(dbObjPropIris);
        newObjPropIris.removeAll(originalObjPropLines.keySet());

        java.util.Set<String> newDataPropIris = new java.util.LinkedHashSet<>(dbDataPropIris);
        newDataPropIris.removeAll(originalDataPropLines.keySet());

        // 需要删除的（原始 TTL 中存在但数据库中不存在）
        java.util.Set<String> removedClassIris = new java.util.LinkedHashSet<>(originalClassLines.keySet());
        removedClassIris.removeAll(dbClassIris);

        java.util.Set<String> removedObjPropIris = new java.util.LinkedHashSet<>(originalObjPropLines.keySet());
        removedObjPropIris.removeAll(dbObjPropIris);

        java.util.Set<String> removedDataPropIris = new java.util.LinkedHashSet<>(originalDataPropLines.keySet());
        removedDataPropIris.removeAll(dbDataPropIris);

        // 构建要删除的行号集合（整个三元组块）
        java.util.Set<Integer> linesToRemove = new java.util.HashSet<>();
        for (String iri : removedClassIris) {
            int startLine = originalClassLines.get(iri);
            for (int j = startLine; j < originalLines.size(); j++) {
                linesToRemove.add(j);
                if (originalLines.get(j).trim().endsWith(".")) break;
            }
        }
        for (String iri : removedObjPropIris) {
            int startLine = originalObjPropLines.get(iri);
            for (int j = startLine; j < originalLines.size(); j++) {
                linesToRemove.add(j);
                if (originalLines.get(j).trim().endsWith(".")) break;
            }
        }
        for (String iri : removedDataPropIris) {
            int startLine = originalDataPropLines.get(iri);
            for (int j = startLine; j < originalLines.size(); j++) {
                linesToRemove.add(j);
                if (originalLines.get(j).trim().endsWith(".")) break;
            }
        }

        // 需要更新的类/属性（IRI 存在于原始 TTL 和数据库中，内容可能有变化）
        java.util.Map<Integer, String> lineUpdates = new java.util.LinkedHashMap<>();  // 行号 -> 新内容
        for (java.util.Map.Entry<String, ObjectType> entry : dbClassMap.entrySet()) {
            String iri = entry.getKey();
            if (originalClassLines.containsKey(iri)) {
                String newBlock = buildClassBlock(entry.getValue(), prefixMap);
                if (newBlock != null) {
                    int startLine = originalClassLines.get(iri);
                    // 找到块的结束行
                    int endLine = startLine;
                    for (int j = startLine; j < originalLines.size(); j++) {
                        endLine = j;
                        if (originalLines.get(j).trim().endsWith(".")) break;
                    }
                    // 标记要替换的行
                    for (int j = startLine; j <= endLine; j++) {
                        lineUpdates.put(j, null); // 标记为删除
                    }
                    lineUpdates.put(startLine, newBlock); // 标记为插入新内容
                }
            }
        }
        for (java.util.Map.Entry<String, LinkType> entry : dbObjPropMap.entrySet()) {
            String iri = entry.getKey();
            if (originalObjPropLines.containsKey(iri)) {
                String newBlock = buildObjPropBlock(entry.getValue(), prefixMap);
                if (newBlock != null) {
                    int startLine = originalObjPropLines.get(iri);
                    int endLine = startLine;
                    for (int j = startLine; j < originalLines.size(); j++) {
                        endLine = j;
                        if (originalLines.get(j).trim().endsWith(".")) break;
                    }
                    for (int j = startLine; j <= endLine; j++) {
                        lineUpdates.put(j, null);
                    }
                    lineUpdates.put(startLine, newBlock);
                }
            }
        }
        // DatatypeProperty 更新
        for (java.util.Map.Entry<String, java.util.Map<String, String>> entry : dbDataPropMap.entrySet()) {
            String iri = entry.getKey();
            if (originalDataPropLines.containsKey(iri)) {
                String newBlock = buildDataPropBlock(entry.getValue(), prefixMap);
                if (newBlock != null) {
                    int startLine = originalDataPropLines.get(iri);
                    int endLine = startLine;
                    for (int j = startLine; j < originalLines.size(); j++) {
                        endLine = j;
                        if (originalLines.get(j).trim().endsWith(".")) break;
                    }
                    for (int j = startLine; j <= endLine; j++) {
                        lineUpdates.put(j, null);
                    }
                    lineUpdates.put(startLine, newBlock);
                }
            }
        }

        // ===== 生成最终 TTL =====
        StringBuilder result = new StringBuilder();
        // 合并所有要跳过的行
        java.util.Set<Integer> skipLines = new java.util.HashSet<>(linesToRemove);
        for (java.util.Map.Entry<Integer, String> entry : lineUpdates.entrySet()) {
            if (entry.getValue() == null) skipLines.add(entry.getKey());
        }

        for (int i = 0; i < originalLines.size(); i++) {
            if (skipLines.contains(i)) {
                // 检查是否是有替换内容的行
                if (lineUpdates.containsKey(i) && lineUpdates.get(i) != null) {
                    result.append(lineUpdates.get(i));
                }
                continue;
            }
            result.append(originalLines.get(i)).append("\n");

            // 在对象属性区块标记前追加新类
            if (!newClassIris.isEmpty() && objPropSectionStart >= 0 && i == objPropSectionStart - 1) {
                for (String iri : newClassIris) {
                    result.append(buildClassBlock(dbClassMap.get(iri), prefixMap));
                }
            }
            // 在数据属性区块标记前追加新对象属性
            if (!newObjPropIris.isEmpty() && dataPropSectionStart >= 0 && i == dataPropSectionStart - 1) {
                for (String iri : newObjPropIris) {
                    result.append(buildObjPropBlock(dbObjPropMap.get(iri), prefixMap));
                }
            }
            // 在文件末尾追加新增内容（当没有区块标记时）
            if (i == originalLines.size() - 1) {
                // 没有对象属性区块标记时，新类追加到文件末尾
                if (!newClassIris.isEmpty() && objPropSectionStart < 0) {
                    for (String iri : newClassIris) {
                        result.append(buildClassBlock(dbClassMap.get(iri), prefixMap));
                    }
                }
                // 没有数据属性区块标记时，新对象属性追加到文件末尾
                if (!newObjPropIris.isEmpty() && dataPropSectionStart < 0) {
                    for (String iri : newObjPropIris) {
                        result.append(buildObjPropBlock(dbObjPropMap.get(iri), prefixMap));
                    }
                }
                // 新数据属性追加到文件末尾
                if (!newDataPropIris.isEmpty()) {
                    if (dataPropSectionStart < 0) {
                        result.append("\n# ===== 数据属性 =====\n");
                    }
                    for (String iri : newDataPropIris) {
                        result.append(buildDataPropBlock(dbDataPropMap.get(iri), prefixMap));
                    }
                }
            }
        }

        return result.toString();
    }

    /**
     * 从 TTL 行中提取主语 IRI（使用前缀映射还原为完整 IRI）
     */
    private String extractSubjectIri(String line, java.util.Map<String, String> prefixMap) {
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("@prefix")) return null;
        // 提取主语（冒号前缀形式，如 :Customer 或 prop:hasName）
        String subject;
        if (trimmed.startsWith("<") && trimmed.contains(">")) {
            subject = trimmed.substring(1, trimmed.indexOf('>'));
        } else {
            int spaceIdx = trimmed.indexOf(' ');
            if (spaceIdx <= 0) return null;
            subject = trimmed.substring(0, spaceIdx);
        }
        // 还原前缀为完整 IRI
        if (subject.startsWith("<") && subject.endsWith(">")) {
            return subject.substring(1, subject.length() - 1);
        }
        int colonIdx = subject.indexOf(':');
        if (colonIdx > 0) {
            String prefix = subject.substring(0, colonIdx);
            String local = subject.substring(colonIdx + 1);
            String ns = prefixMap.get(prefix.isEmpty() ? "" : prefix);
            // 空前缀 "" 对应 default namespace
            if (ns == null) {
                // 尝试不带冒号的前缀（即默认命名空间）
                ns = prefixMap.get("");
                if (ns != null) {
                    return ns + local;
                }
                return null;
            }
            return ns + local;
        }
        return null;
    }

    /** 从 Jena Model 中提取前缀映射 */
    private java.util.Map<String, String> extractPrefixesFromModel(Model model) {
        java.util.Map<String, String> prefixMap = new java.util.LinkedHashMap<>();
        // 预置常用前缀
        prefixMap.put("owl", "http://www.w3.org/2002/07/owl#");
        prefixMap.put("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        prefixMap.put("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
        prefixMap.put("xsd", "http://www.w3.org/2001/XMLSchema#");
        try {
            model.lock();
            java.util.Iterator<String> prefixes = model.listNameSpaces();
            while (prefixes.hasNext()) {
                String ns = prefixes.next();
                String prefix = model.getNsURIPrefix(ns);
                if (prefix != null && !prefixMap.containsKey(prefix)) {
                    prefixMap.put(prefix, ns);
                }
            }
        } catch (Exception ignored) {}
        return prefixMap;
    }

    /** 从 TTL 行中提取主语（第一个 token，如 ":Customer" 或 "prop:hasName"） */
    private String extractSubject(String trimmedLine) {
        trimmedLine = trimmedLine.trim();
        // 移除行首空白
        int end = trimmedLine.length();
        for (int i = 0; i < trimmedLine.length(); i++) {
            char c = trimmedLine.charAt(i);
            if (Character.isWhitespace(c) || c == '<' || c == ';') {
                end = i;
                break;
            }
        }
        return trimmedLine.substring(0, end);
    }

    /** 展开前缀缩写为完整 IRI */
    private String expandPrefix(String shortForm, java.util.Map<String, String> prefixMap) {
        if (shortForm == null) return null;
        if (shortForm.startsWith("<") && shortForm.endsWith(">")) {
            return shortForm.substring(1, shortForm.length() - 1);
        }
        int colonIdx = shortForm.indexOf(':');
        if (colonIdx > 0) {
            String prefix = shortForm.substring(0, colonIdx);
            String local = shortForm.substring(colonIdx + 1);
            String ns = prefixMap.get(prefix);
            if (ns != null) return ns + local;
            // 尝试默认命名空间
            ns = prefixMap.get("");
            if (ns != null) return ns + local;
        }
        return null;
    }

    /** 从 TTL 块中提取指定属性的值（文本解析方式，用于 Jena 失败时的回退） */
    private String extractTextProperty(String[] lines, int startLine, String propertyName,
                                        java.util.Map<String, String> prefixMap) {
        for (int i = startLine; i < lines.length && i < startLine + 20; i++) {
            String trimmed = lines[i].trim();
            if (trimmed.endsWith(".")) break; // 块结束
            if (trimmed.contains(propertyName)) {
                // 提取属性值，可能是缩写 IRI 或完整 IRI
                String value = trimmed.split(propertyName)[1].trim()
                        .replaceAll("[;,\\s\\.].*$", "").trim();
                if (value.startsWith("\"")) {
                    // 字面量值，提取引号内内容
                    int end = value.indexOf('"', 1);
                    return end > 0 ? value.substring(1, end) : value;
                }
                String expanded = expandPrefix(value, prefixMap);
                return expanded != null ? expanded : value;
            }
        }
        return null;
    }

    /**
     * 构建类定义的 TTL 块
     */
    private String buildClassBlock(ObjectType obj, java.util.Map<String, String> prefixMap) {
        if (obj.getIri() == null || obj.getIri().isBlank()) return "";
        String shortIri = shortenIri(obj.getIri(), prefixMap);
        StringBuilder sb = new StringBuilder();
        sb.append(shortIri).append(" a owl:Class ;\n");
        sb.append("    rdfs:label \"").append(obj.getLabel() != null ? obj.getLabel() : "").append("\"");
        if (obj.getParentIri() != null && !obj.getParentIri().isBlank()) {
            sb.append(" ;\n    rdfs:subClassOf ").append(shortenIri(obj.getParentIri(), prefixMap));
        }
        sb.append(" .\n");
        return sb.toString();
    }

    /**
     * 构建对象属性的 TTL 块
     */
    private String buildObjPropBlock(LinkType link, java.util.Map<String, String> prefixMap) {
        if (link.getIri() == null || link.getIri().isBlank()) return "";
        String shortIri = shortenIri(link.getIri(), prefixMap);
        StringBuilder sb = new StringBuilder();
        sb.append(shortIri).append(" a owl:ObjectProperty ;\n");
        sb.append("    rdfs:label \"").append(link.getLabel() != null ? link.getLabel() : "").append("\"");
        if (link.getSourceType() != null && !link.getSourceType().isBlank()) {
            sb.append(" ;\n    rdfs:domain ").append(shortenIri(link.getSourceType(), prefixMap));
        }
        if (link.getTargetType() != null && !link.getTargetType().isBlank()) {
            sb.append(" ;\n    rdfs:range ").append(shortenIri(link.getTargetType(), prefixMap));
        }
        sb.append(" .\n");
        return sb.toString();
    }

    /**
     * 构建数据属性的 TTL 块
     */
    private String buildDataPropBlock(java.util.Map<String, String> prop, java.util.Map<String, String> prefixMap) {
        String iri = prop.getOrDefault("iri", "");
        if (iri.isBlank()) return "";
        String shortIri = shortenIri(iri, prefixMap);
        StringBuilder sb = new StringBuilder();
        sb.append(shortIri).append(" a owl:DatatypeProperty ;\n");
        sb.append("    rdfs:label \"").append(prop.getOrDefault("label", "")).append("\"");
        String domain = prop.get("domain");
        if (domain != null && !domain.isBlank()) {
            sb.append(" ;\n    rdfs:domain ").append(shortenIri(domain, prefixMap));
        }
        String range = prop.get("range");
        if (range != null && !range.isBlank()) {
            sb.append(" ;\n    rdfs:range ").append(formatRangeValue(range));
        } else {
            sb.append(" ;\n    rdfs:range xsd:string");
        }
        sb.append(" .\n");
        return sb.toString();
    }

    /**
     * 格式化 DatatypeProperty 的 range 值，确保 TTL 语法正确
     * - 已有尖括号的完整 URI 保持不变：<http://...>
     * - 无尖括号的完整 URI 自动补尖括号：http://... → <http://...>
     * - 前缀缩写形式保持不变：xsd:string
     */
    private String formatRangeValue(String range) {
        if (range == null || range.isBlank()) return "xsd:string";
        String trimmed = range.trim();
        if (trimmed.startsWith("<") && trimmed.endsWith(">")) return trimmed;
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return "<" + trimmed + ">";
        }
        return trimmed;
    }

    /**
     * 将完整 IRI 转换为前缀缩写形式
     */
    private String shortenIri(String fullIri, java.util.Map<String, String> prefixMap) {
        if (fullIri == null || fullIri.isBlank()) return ":Unknown";
        // 查找匹配的前缀
        for (java.util.Map.Entry<String, String> entry : prefixMap.entrySet()) {
            String prefix = entry.getKey();
            String ns = entry.getValue();
            if (fullIri.startsWith(ns)) {
                String local = fullIri.substring(ns.length());
                if (prefix.isEmpty()) {
                    return ":" + local;
                }
                return prefix + ":" + local;
            }
        }
        // 没有匹配的前缀，返回完整 IRI
        return "<" + fullIri + ">";
    }

    /**
     * 当 Jena 解析 TTL 失败时，手动从 @prefix 行提取前缀映射
     */
    private java.util.Map<String, String> extractPrefixesManually(List<String> lines) {
        java.util.Map<String, String> prefixes = new java.util.LinkedHashMap<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("@prefix")) {
                try {
                    // @prefix xsd: <http://...> .
                    String content = trimmed.substring("@prefix".length()).trim();
                    if (content.endsWith(".")) content = content.substring(0, content.length() - 1).trim();
                    int colonIdx = content.indexOf(':');
                    if (colonIdx > 0) {
                        String prefix = content.substring(0, colonIdx).trim();
                        String rest = content.substring(colonIdx + 1).trim();
                        if (rest.startsWith("<") && rest.endsWith(">")) {
                            prefixes.put(prefix, rest.substring(1, rest.length() - 1));
                        }
                    }
                } catch (Exception ignored) {}
            }
        }
        return prefixes;
    }

    /**
     * 全新生成 TTL（无原始文件时使用）
     */
    private String buildTtlFromScratch(Ontology ontology, List<ObjectType> objectTypes, List<LinkType> linkTypes) {
        // 从现有数据中动态推断前缀
        String classPrefix = "http://ontomind.org/ontology#";
        for (ObjectType obj : objectTypes) {
            if (obj.getIri() != null && obj.getIri().contains("#")) {
                classPrefix = obj.getIri().substring(0, obj.getIri().lastIndexOf('#') + 1);
                break;
            }
        }

        StringBuilder ttl = new StringBuilder();
        ttl.append("@prefix : <").append(classPrefix).append("> .\n");
        ttl.append("@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n");
        ttl.append("@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n");
        ttl.append("@prefix owl: <http://www.w3.org/2002/07/owl#> .\n");
        ttl.append("@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n");
        ttl.append("@prefix swrl: <http://www.w3.org/2003/11/swrl#> .\n");
        ttl.append("@prefix swrlb: <http://www.w3.org/2003/11/swrlb#> .\n\n");
        ttl.append(":Ontology a owl:Ontology ;\n");
        ttl.append("    rdfs:label \"").append(ontology.getName() != null ? ontology.getName() : "OntoMind 本体").append("\" ;\n");
        ttl.append("    owl:versionInfo \"v").append(ontology.getVersion() != null ? ontology.getVersion() : "1.0.0").append("\" .\n\n");

        java.util.Map<String, String> prefixMap = new java.util.LinkedHashMap<>();
        prefixMap.put("", classPrefix);
        prefixMap.put("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        prefixMap.put("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
        prefixMap.put("owl", "http://www.w3.org/2002/07/owl#");
        prefixMap.put("xsd", "http://www.w3.org/2001/XMLSchema#");

        ttl.append("# ===== 类定义 =====\n");
        for (ObjectType obj : objectTypes) {
            ttl.append(buildClassBlock(obj, prefixMap));
        }

        ttl.append("\n# ===== 对象属性（类之间的关系） =====\n");
        for (LinkType link : linkTypes) {
            ttl.append(buildObjPropBlock(link, prefixMap));
        }

        // 数据属性
        StringBuilder dataPropsSection = new StringBuilder();
        for (ObjectType obj : objectTypes) {
            if (obj.getPropertiesJson() != null && !obj.getPropertiesJson().isBlank()) {
                try {
                    java.util.List<java.util.Map<String, String>> dataProps =
                            objectMapper.readValue(obj.getPropertiesJson(), java.util.List.class);
                    for (java.util.Map<String, String> prop : dataProps) {
                        dataPropsSection.append(buildDataPropBlock(prop, prefixMap));
                    }
                } catch (Exception ignored) {}
            }
        }
        if (dataPropsSection.length() > 0) {
            ttl.append("\n# ===== 数据属性 =====\n");
            ttl.append(dataPropsSection);
        }

        return ttl.toString();
    }
}
