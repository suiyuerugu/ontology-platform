package com.ontomind.ontology.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.common.exception.BusinessException;
import com.ontomind.common.exception.NotFoundException;
import com.ontomind.ontology.model.LinkType;
import com.ontomind.ontology.model.ObjectType;
import com.ontomind.ontology.model.Ontology;
import com.ontomind.ontology.repository.LinkTypeRepository;
import com.ontomind.ontology.repository.ObjectTypeRepository;
import com.ontomind.ontology.repository.OntologyRepository;
import com.ontomind.ontology.service.OntologyService;
import com.ontomind.ontology.service.owl.OntologyOwlExporter;
import com.ontomind.ontology.service.owl.OntologyOwlImporter;
import com.ontomind.ontology.service.reasoning.OntologyConsistencyChecker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;

/**
 * 本体服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OntologyServiceImpl implements OntologyService {

    private final OntologyRepository ontologyRepository;
    private final ObjectTypeRepository objectTypeRepository;
    private final LinkTypeRepository linkTypeRepository;
    private final ObjectMapper objectMapper;
    private final OntologyOwlExporter ontologyOwlExporter;
    private final OntologyOwlImporter ontologyOwlImporter;
    private final OntologyConsistencyChecker ontologyConsistencyChecker;

    @Value("${file.storage.local.base-dir:./storage}")
    private String storageBaseDir;

    @Override
    @Transactional
    public Ontology create(Ontology ontology) {
        Ontology saved = ontologyRepository.save(ontology);
        log.info("本体创建成功: {} ({})", saved.getName(), saved.getId());
        return saved;
    }

    @Override
    public List<Ontology> list(String tenantId) {
        return ontologyRepository.findByTenantId(tenantId);
    }

    @Override
    public Ontology getById(String id) {
        return ontologyRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("本体", id));
    }

    @Override
    @Transactional
    public Ontology update(String id, Ontology ontology) {
        Ontology existing = getById(id);
        if (ontology.getName() != null) {
            existing.setName(ontology.getName());
        }
        if (ontology.getDescription() != null) {
            existing.setDescription(ontology.getDescription());
        }
        if (ontology.getVersion() != null) {
            existing.setVersion(ontology.getVersion());
        }
        if (ontology.getIndustryOntology() != null) {
            existing.setIndustryOntology(ontology.getIndustryOntology());
        }
        if (ontology.getStatus() != null) {
            existing.setStatus(ontology.getStatus());
        }
        Ontology saved = ontologyRepository.save(existing);
        log.info("本体更新成功: {} ({})", saved.getName(), saved.getId());
        return saved;
    }

    @Override
    @Transactional
    public void delete(String id) {
        Ontology existing = getById(id);
        // 同时删除关联的对象类型和关联类型
        objectTypeRepository.deleteByOntologyId(id);
        linkTypeRepository.deleteByOntologyId(id);
        ontologyRepository.delete(existing);
        log.info("本体删除成功: {} ({})", existing.getName(), existing.getId());
    }

    @Override
    public ObjectType createObjectType(String ontologyId, ObjectType objectType) {
        getById(ontologyId); // 验证本体存在
        objectType.setOntologyId(ontologyId);
        ObjectType saved = objectTypeRepository.save(objectType);
        log.info("创建对象类型: {} ({})", saved.getLabel(), saved.getId());
        return saved;
    }

    @Override
    public void deleteObjectType(String id) {
        objectTypeRepository.deleteById(id);
        log.info("删除对象类型: {}", id);
    }

    @Override
    @Transactional
    public ObjectType updateObjectPosition(String objectTypeId, Map<String, Double> position) {
        ObjectType ot = objectTypeRepository.findById(objectTypeId)
                .orElseThrow(() -> new NotFoundException("对象类型", objectTypeId));
        try {
            ot.setPositionJson(objectMapper.writeValueAsString(position));
            ObjectType saved = objectTypeRepository.save(ot);
            log.info("更新对象类型位置: {} ({})", saved.getLabel(), saved.getId());
            return saved;
        } catch (Exception e) {
            log.error("序列化位置信息失败", e);
            throw new BusinessException("保存位置信息失败: " + e.getMessage());
        }
    }

    @Override
    public ObjectType updateObjectType(String id, ObjectType objectType) {
        ObjectType existing = objectTypeRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("对象类型", id));
        if (objectType.getIri() != null) existing.setIri(objectType.getIri());
        if (objectType.getLabel() != null) existing.setLabel(objectType.getLabel());
        if (objectType.getParentIri() != null) existing.setParentIri(objectType.getParentIri());
        if (objectType.getDescription() != null) existing.setDescription(objectType.getDescription());
        if (objectType.getPropertiesJson() != null) existing.setPropertiesJson(objectType.getPropertiesJson());
        ObjectType saved = objectTypeRepository.save(existing);
        log.info("更新对象类型: {} ({})", saved.getLabel(), saved.getId());
        return saved;
    }

    @Override
    public LinkType createLinkType(String ontologyId, LinkType linkType) {
        getById(ontologyId); // 验证本体存在
        linkType.setOntologyId(ontologyId);
        LinkType saved = linkTypeRepository.save(linkType);
        log.info("创建关联类型: {} ({})", saved.getLabel(), saved.getId());
        return saved;
    }

    @Override
    public LinkType updateLinkType(String id, LinkType linkType) {
        LinkType existing = linkTypeRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("关联类型", id));
        if (linkType.getIri() != null) existing.setIri(linkType.getIri());
        if (linkType.getLabel() != null) existing.setLabel(linkType.getLabel());
        if (linkType.getSourceType() != null) existing.setSourceType(linkType.getSourceType());
        if (linkType.getTargetType() != null) existing.setTargetType(linkType.getTargetType());
        if (linkType.getDescription() != null) existing.setDescription(linkType.getDescription());
        LinkType saved = linkTypeRepository.save(existing);
        log.info("更新关联类型: {} ({})", saved.getLabel(), saved.getId());
        return saved;
    }

    @Override
    public void deleteLinkType(String id) {
        linkTypeRepository.deleteById(id);
        log.info("删除关联类型: {}", id);
    }

    @Override
    public List<ObjectType> listObjectTypes(String ontologyId) {
        getById(ontologyId); // 验证本体存在
        return objectTypeRepository.findByOntologyId(ontologyId);
    }

    @Override
    public List<LinkType> listLinkTypes(String ontologyId) {
        getById(ontologyId); // 验证本体存在
        return linkTypeRepository.findByOntologyId(ontologyId);
    }

    @Override
    public String exportOntology(String id, String format) {
        Ontology ontology = getById(id);
        List<ObjectType> objectTypes = objectTypeRepository.findByOntologyId(id);
        List<LinkType> linkTypes = linkTypeRepository.findByOntologyId(id);

        log.info("导出本体: {} ({}), 格式: {}", ontology.getName(), id, format);

        // 根据格式选择导出方式
        String normalizedFormat = format.toLowerCase();

        if (isOwlFormat(normalizedFormat)) {
            // 使用 OWL 导出器
            return ontologyOwlExporter.exportToOwl(ontology, objectTypes, linkTypes, normalizedFormat);
        } else if ("json".equals(normalizedFormat)) {
            // 返回 JSON 格式（内部格式）
            Map<String, Object> exportData = new LinkedHashMap<>();
            exportData.put("ontology", ontology);
            exportData.put("objectTypes", objectTypes);
            exportData.put("linkTypes", linkTypes);
            exportData.put("exportedAt", new Date().toString());
            exportData.put("format", format);

            try {
                return objectMapper.writeValueAsString(exportData);
            } catch (Exception e) {
                log.error("导出本体序列化失败", e);
                throw new BusinessException("导出本体序列化失败: " + e.getMessage());
            }
        } else {
            throw new BusinessException("不支持的导出格式: " + format +
                "。支持的格式: json, rdfxml, turtle, jsonld, owlxml, functional, manchester");
        }
    }

    @Override
    @Transactional
    public Map<String, Object> importOntology(String id, String content, String format) {
        try {
            log.info("导入本体: id={}, format={}", id, format);

            String normalizedFormat = format.toLowerCase();
            Ontology ontology;
            List<ObjectType> objectTypes;
            List<LinkType> linkTypes;

            if (isOwlFormat(normalizedFormat)) {
                // 使用OWL导入器
                OntologyOwlImporter.OwlImportResult importResult = ontologyOwlImporter.importFromOwl(content, normalizedFormat);
                ontology = importResult.getOntology();
                objectTypes = importResult.getObjectTypes();
                linkTypes = importResult.getLinkTypes();
            } else if ("json".equals(normalizedFormat)) {
                // 原有的JSON导入逻辑
                @SuppressWarnings("unchecked")
                Map<String, Object> importData = objectMapper.readValue(content, Map.class);

                // 解析本体基本信息
                @SuppressWarnings("unchecked")
                Map<String, Object> ontologyMap = (Map<String, Object>) importData.get("ontology");
                ontology = objectMapper.convertValue(ontologyMap, Ontology.class);
                ontology.setId(null); // 生成新ID

                // 导入对象类型
                objectTypes = new ArrayList<>();
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> objectTypeMaps = (List<Map<String, Object>>) importData.get("objectTypes");
                if (objectTypeMaps != null) {
                    for (Map<String, Object> otMap : objectTypeMaps) {
                        ObjectType objectType = objectMapper.convertValue(otMap, ObjectType.class);
                        objectType.setId(null);
                        objectTypes.add(objectType);
                    }
                }

                // 导入关联类型
                linkTypes = new ArrayList<>();
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> linkTypeMaps = (List<Map<String, Object>>) importData.get("linkTypes");
                if (linkTypeMaps != null) {
                    for (Map<String, Object> ltMap : linkTypeMaps) {
                        LinkType linkType = objectMapper.convertValue(ltMap, LinkType.class);
                        linkType.setId(null);
                        linkTypes.add(linkType);
                    }
                }
            } else {
                throw new BusinessException("不支持的导入格式: " + format +
                        "。支持的格式: json, rdfxml, turtle, jsonld, owlxml, functional, manchester");
            }

            // 保存本体（如果id不为空，则更新现有本体；否则创建新本体）
            if (id != null && !id.trim().isEmpty()) {
                // 更新现有本体
                Ontology existing = getById(id);
                if (ontology.getName() != null) existing.setName(ontology.getName());
                if (ontology.getDescription() != null) existing.setDescription(ontology.getDescription());
                if (ontology.getVersion() != null) existing.setVersion(ontology.getVersion());
                if (ontology.getIndustryOntology() != null) existing.setIndustryOntology(ontology.getIndustryOntology());
                ontology = ontologyRepository.save(existing);
            } else {
                // 创建新本体
                ontology = ontologyRepository.save(ontology);
            }

            // 保存对象类型和关联类型
            for (ObjectType objectType : objectTypes) {
                objectType.setOntologyId(ontology.getId());
                objectTypeRepository.save(objectType);
            }

            for (LinkType linkType : linkTypes) {
                linkType.setOntologyId(ontology.getId());
                linkTypeRepository.save(linkType);
            }

            // 更新统计
            updateCounts(ontology);

            log.info("本体导入成功: {} ({}), 类: {}, 属性: {}",
                    ontology.getName(), ontology.getId(), objectTypes.size(), linkTypes.size());

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ontology", ontology);
            result.put("objectTypeCount", objectTypes.size());
            result.put("linkTypeCount", linkTypes.size());
            result.put("imported", true);
            result.put("message", "导入成功");
            result.put("format", format);
            return result;

        } catch (Exception e) {
            log.error("本体导入失败", e);
            throw new BusinessException("本体导入失败: " + e.getMessage());
        }
    }

    @Override
    public Map<String, Object> validateOntology(String id) {
        Ontology ontology = getById(id);
        List<ObjectType> objectTypes = objectTypeRepository.findByOntologyId(id);
        List<LinkType> linkTypes = linkTypeRepository.findByOntologyId(id);

        // 使用一致性检查器进行全面的验证
        OntologyConsistencyChecker.ConsistencyCheckResult checkResult =
            ontologyConsistencyChecker.checkOntologyConsistency(ontology, objectTypes, linkTypes);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ontologyId", id);
        result.put("ontologyName", ontology.getName());
        result.put("valid", checkResult.isValid());
        result.put("errors", checkResult.getErrors());
        result.put("warnings", checkResult.getWarnings());
        result.put("classCount", objectTypes.size());
        result.put("propertyCount", linkTypes.size());
        result.put("checkedAt", checkResult.getCheckedAt() != null ? checkResult.getCheckedAt() : new java.util.Date());
        result.put("layers", checkResult.getLayers());

        // 添加详细的本体信息
        result.put("ontology", Map.of(
            "id", ontology.getId(),
            "name", ontology.getName(),
            "version", ontology.getVersion(),
            "status", ontology.getStatus()
        ));

        log.info("本体 {} 验证完成: valid={}, errors={}, warnings={}",
                ontology.getName(), checkResult.isValid(),
                checkResult.getErrors().size(), checkResult.getWarnings().size());

        return result;
    }

    /**
     * 判断是否为 OWL 格式
     */
    private boolean isOwlFormat(String format) {
        return switch (format.toLowerCase()) {
            case "rdfxml", "xml", "rdf/xml",
                 "turtle", "ttl",
                 "jsonld", "json-ld",
                 "owlxml", "owl/xml",
                 "functional", "ofn",
                 "manchester" -> true;
            default -> false;
        };
    }

    /**
     * 更新本体的类和属性计数
     */
    private void updateCounts(Ontology ontology) {
        int classCount = objectTypeRepository.findByOntologyId(ontology.getId()).size();
        int propertyCount = linkTypeRepository.findByOntologyId(ontology.getId()).size();
        ontology.setClassCount(classCount);
        ontology.setPropertyCount(propertyCount);
        ontologyRepository.save(ontology);
    }

    // 以下为兼容控制器添加的方法实现

    @Override
    public List<Ontology> findAll() {
        // 返回所有本体，忽略tenantId（简化实现）
        return ontologyRepository.findAll();
    }

    @Override
    public Ontology findById(String id) {
        return getById(id);
    }

    @Override
    public List<ObjectType> findObjectTypes(String ontologyId) {
        return listObjectTypes(ontologyId);
    }

    @Override
    public List<LinkType> findLinkTypes(String ontologyId) {
        return listLinkTypes(ontologyId);
    }

    @Override
    public Map<String, Object> exportOntology(String id) {
        // 默认使用JSON格式
        String json = exportOntology(id, "json");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("exportedData", json);
        result.put("format", "json");
        result.put("ontologyId", id);
        return result;
    }

    @Override
    public Ontology importOntology(Map<String, Object> importData) {
        // 简化实现：直接创建新本体
        try {
            ObjectMapper mapper = new ObjectMapper();
            String content = mapper.writeValueAsString(importData);
            Map<String, Object> result = importOntology(null, content, "json");
            return (Ontology) result.get("ontology");
        } catch (Exception e) {
            log.error("导入本体失败", e);
            throw new BusinessException("导入本体失败: " + e.getMessage());
        }
    }

    @Override
    public Map<String, Object> validate(String id) {
        return validateOntology(id);
    }

    @Override
    @Transactional
    public Map<String, Object> autoFix(String id, List<Integer> selectedErrorIndices) {
        Ontology ontology = getById(id);
        List<ObjectType> objectTypes = objectTypeRepository.findByOntologyId(id);
        List<LinkType> linkTypes = linkTypeRepository.findByOntologyId(id);

        // 先执行校验获取完整错误列表
        OntologyConsistencyChecker.ConsistencyCheckResult checkResult =
                ontologyConsistencyChecker.checkOntologyConsistency(ontology, objectTypes, linkTypes);
        List<String> allErrors = checkResult.getErrors();

        if (allErrors.isEmpty()) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("fixed", false);
            result.put("message", "没有需要修复的错误");
            return result;
        }

        // 过滤出用户选择的错误
        List<String> selectedErrors = new ArrayList<>();
        for (Integer idx : selectedErrorIndices) {
            if (idx != null && idx >= 0 && idx < allErrors.size()) {
                selectedErrors.add(allErrors.get(idx));
            }
        }

        if (selectedErrors.isEmpty()) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("fixed", false);
            result.put("message", "未选择任何错误项");
            return result;
        }

        List<String> fixDetails = new ArrayList<>();
        List<String> skippedErrors = new ArrayList<>();

        // 将 IRI → ObjectType / LinkType 建索引，方便后续查找
        Map<String, ObjectType> iriToObjType = new HashMap<>();
        Map<String, List<ObjectType>> iriToObjTypes = new LinkedHashMap<>();
        for (ObjectType ot : objectTypes) {
            if (ot.getIri() != null) {
                iriToObjType.put(ot.getIri(), ot);
                iriToObjTypes.computeIfAbsent(ot.getIri(), k -> new ArrayList<>()).add(ot);
            }
        }
        Map<String, List<LinkType>> iriToLinkTypes = new LinkedHashMap<>();
        Map<String, LinkType> iriToLinkType = new HashMap<>();
        for (LinkType lt : linkTypes) {
            if (lt.getIri() != null) {
                iriToLinkTypes.computeIfAbsent(lt.getIri(), k -> new ArrayList<>()).add(lt);
                iriToLinkType.put(lt.getIri(), lt);
            }
        }
        // 通过 label 查找 ObjectType
        Map<String, ObjectType> labelToObjType = new HashMap<>();
        for (ObjectType ot : objectTypes) {
            if (ot.getLabel() != null) {
                labelToObjType.put(ot.getLabel(), ot);
            }
        }
        Map<String, LinkType> labelToLinkType = new HashMap<>();
        for (LinkType lt : linkTypes) {
            if (lt.getLabel() != null) {
                labelToLinkType.put(lt.getLabel(), lt);
            }
        }

        for (String error : selectedErrors) {
            boolean fixed = false;

            // === 1. 对象类型缺少标签 ===
            if (error.contains("对象类型缺少标签") && error.contains("[IRI:")) {
                int iriStart = error.indexOf("[IRI:") + 5;
                int iriEnd = error.indexOf("]", iriStart);
                if (iriEnd > iriStart) {
                    String iri = error.substring(iriStart, iriEnd).trim();
                    List<ObjectType> matched = iriToObjTypes.getOrDefault(iri, List.of());
                    for (ObjectType ot : matched) {
                        String autoLabel = extractLabelFromIri(iri);
                        ot.setLabel(autoLabel);
                        objectTypeRepository.save(ot);
                        fixDetails.add("已为对象类型 [" + iri + "] 自动补充标签: \"" + autoLabel + "\"");
                        fixed = true;
                    }
                }
            }

            // === 2. 对象类型缺少 IRI ===
            if (!fixed && error.contains("对象类型缺少 IRI") && error.contains("[Label:")) {
                int labelStart = error.indexOf("[Label:") + 7;
                int labelEnd = error.indexOf("]", labelStart);
                if (labelEnd > labelStart) {
                    String label = error.substring(labelStart, labelEnd).trim();
                    ObjectType ot = labelToObjType.get(label);
                    if (ot != null) {
                        String autoIri = "http://ontomind.org/ontology#" + label.replaceAll("[\\s/]+", "_");
                        ot.setIri(autoIri);
                        objectTypeRepository.save(ot);
                        fixDetails.add("已为对象类型 [\"" + label + "\"] 自动生成 IRI: " + autoIri);
                        fixed = true;
                    }
                }
            }

            // === 3. 关联类型缺少标签 ===
            if (!fixed && error.contains("关联类型缺少标签") && error.contains("[IRI:")) {
                int iriStart = error.indexOf("[IRI:") + 5;
                int iriEnd = error.indexOf("]", iriStart);
                if (iriEnd > iriStart) {
                    String iri = error.substring(iriStart, iriEnd).trim();
                    List<LinkType> matched = iriToLinkTypes.getOrDefault(iri, List.of());
                    for (LinkType lt : matched) {
                        String autoLabel = extractLabelFromIri(iri);
                        lt.setLabel(autoLabel);
                        linkTypeRepository.save(lt);
                        fixDetails.add("已为关联类型 [" + iri + "] 自动补充标签: \"" + autoLabel + "\"");
                        fixed = true;
                    }
                }
            }

            // === 4. 关联类型缺少 IRI ===
            if (!fixed && error.contains("关联类型缺少 IRI") && error.contains("[Label:")) {
                int labelStart = error.indexOf("[Label:") + 7;
                int labelEnd = error.indexOf("]", labelStart);
                if (labelEnd > labelStart) {
                    String label = error.substring(labelStart, labelEnd).trim();
                    LinkType lt = labelToLinkType.get(label);
                    if (lt != null) {
                        String autoIri = "http://ontomind.org/ontology#" + label.replaceAll("[\\s/]+", "_");
                        lt.setIri(autoIri);
                        linkTypeRepository.save(lt);
                        fixDetails.add("已为关联类型 [\"" + label + "\"] 自动生成 IRI: " + autoIri);
                        fixed = true;
                    }
                }
            }

            // === 5. 关联类型的定义域类不存在 ===
            if (!fixed && error.contains("定义域类不存在:")) {
                int labelStart = error.indexOf("[") + 1;
                int labelEnd = error.indexOf("]", labelStart);
                String linkLabel = labelEnd > labelStart ? error.substring(labelStart, labelEnd).trim() : "";
                int uriStart = error.indexOf("定义域类不存在:") + 8;
                String uri = error.substring(uriStart).split("→")[0].trim();
                for (LinkType lt : linkTypes) {
                    if (!linkLabel.isEmpty() && linkLabel.equals(lt.getLabel()) && uri.equals(lt.getSourceType())) {
                        lt.setSourceType(null);
                        linkTypeRepository.save(lt);
                        fixDetails.add("已清除关联类型 [\"" + linkLabel + "\"] 的无效定义域引用: " + uri);
                        fixed = true;
                        break;
                    }
                }
            }

            // === 6. 关联类型的值域类不存在 ===
            if (!fixed && error.contains("值域类不存在:")) {
                int labelStart = error.indexOf("[") + 1;
                int labelEnd = error.indexOf("]", labelStart);
                String linkLabel = labelEnd > labelStart ? error.substring(labelStart, labelEnd).trim() : "";
                int uriStart = error.indexOf("值域类不存在:") + 7;
                String uri = error.substring(uriStart).split("→")[0].trim();
                for (LinkType lt : linkTypes) {
                    if (!linkLabel.isEmpty() && linkLabel.equals(lt.getLabel()) && uri.equals(lt.getTargetType())) {
                        lt.setTargetType(null);
                        linkTypeRepository.save(lt);
                        fixDetails.add("已清除关联类型 [\"" + linkLabel + "\"] 的无效值域引用: " + uri);
                        fixed = true;
                        break;
                    }
                }
            }

            // === 7. 对象类型的父类不存在 ===
            if (!fixed && error.contains("父类不存在:")) {
                int labelStart = error.indexOf("[") + 1;
                int labelEnd = error.indexOf("]", labelStart);
                String objLabel = labelEnd > labelStart ? error.substring(labelStart, labelEnd).trim() : "";
                int uriStart = error.indexOf("父类不存在:") + 6;
                String uri = error.substring(uriStart).split("→")[0].trim();
                for (ObjectType ot : objectTypes) {
                    if (!objLabel.isEmpty() && objLabel.equals(ot.getLabel()) && uri.equals(ot.getParentIri())) {
                        ot.setParentIri(null);
                        objectTypeRepository.save(ot);
                        fixDetails.add("已清除对象类型 [\"" + objLabel + "\"] 的无效父类引用: " + uri);
                        fixed = true;
                        break;
                    }
                }
            }

            // === 8. 对象类型 IRI 重复 ===
            if (!fixed && error.contains("对象类型 IRI 重复:")) {
                int iriStart = error.indexOf("IRI 重复:") + 8;
                String iri = error.substring(iriStart).split("→")[0].trim();
                List<ObjectType> duplicates = iriToObjTypes.getOrDefault(iri, List.of());
                for (int i = 1; i < duplicates.size(); i++) {
                    ObjectType dup = duplicates.get(i);
                    String newIri = iri + "_" + (i + 1);
                    dup.setIri(newIri);
                    objectTypeRepository.save(dup);
                    fixDetails.add("已将重复的对象类型 IRI [" + iri + "] 重命名为: " + newIri);
                    fixed = true;
                }
            }

            // === 9. 关联类型 IRI 重复 ===
            if (!fixed && error.contains("关联类型 IRI 重复:")) {
                int iriStart = error.indexOf("IRI 重复:") + 8;
                String iri = error.substring(iriStart).split("→")[0].trim();
                List<LinkType> duplicates = iriToLinkTypes.getOrDefault(iri, List.of());
                for (int i = 1; i < duplicates.size(); i++) {
                    LinkType dup = duplicates.get(i);
                    String newIri = iri + "_" + (i + 1);
                    dup.setIri(newIri);
                    linkTypeRepository.save(dup);
                    fixDetails.add("已将重复的关联类型 IRI [" + iri + "] 重命名为: " + newIri);
                    fixed = true;
                }
            }

            // === 10. 循环继承 ===
            if (!fixed && error.contains("检测到循环继承")) {
                // 解析循环路径，如: "涉及路径: A → B → C → A"
                int pathStart = error.indexOf("涉及路径:");
                if (pathStart >= 0) {
                    String pathStr = error.substring(pathStart + 5).split("→")[0].trim();
                    String[] pathNodes = pathStr.split("\\s*→\\s*");
                    // 打断最后一条边：pathNodes[last-1] → pathNodes[last]
                    if (pathNodes.length >= 2) {
                        String childIri = pathNodes[pathNodes.length - 1].trim();
                        // 查找以此 IRI 为 parentIri 的对象类型
                        for (ObjectType ot : objectTypes) {
                            if (childIri.equals(ot.getParentIri())) {
                                ot.setParentIri(null);
                                objectTypeRepository.save(ot);
                                fixDetails.add("已打断循环继承：清除对象类型 [" + (ot.getLabel() != null ? ot.getLabel() : ot.getIri()) + "] 的父类引用 " + childIri);
                                fixed = true;
                                break;
                            }
                        }
                    }
                }
            }

            // === 11. 本体缺少名称 ===
            if (!fixed && error.contains("本体缺少名称")) {
                ontology.setName("未命名本体_" + id.substring(0, 8));
                ontologyRepository.save(ontology);
                fixDetails.add("已为本体补充默认名称: " + ontology.getName());
                fixed = true;
            }

            if (!fixed) {
                skippedErrors.add(error.split("→")[0].trim());
            }
        }

        // 修复后重新生成 TTL 文件
        List<ObjectType> refreshedObjTypes = objectTypeRepository.findByOntologyId(id);
        List<LinkType> refreshedLinkTypes = linkTypeRepository.findByOntologyId(id);

        // 重新生成 TTL 内容
        String ttlContent = regenerateTtlContent(ontology, refreshedObjTypes, refreshedLinkTypes);

        // 保存 TTL 文件
        String ttlPath;
        if (ontology.getTtlPath() != null && !ontology.getTtlPath().isBlank()) {
            ttlPath = ontology.getTtlPath();
        } else {
            ttlPath = storageBaseDir + "/ttl/" + id + ".ttl";
            ontology.setTtlPath(ttlPath);
            ontologyRepository.save(ontology);
        }
        try {
            Files.createDirectories(Paths.get(ttlPath).getParent());
            // 修复TTL语法（中文IRI、SWRL语法等），确保Protégé/OWL API可正确识别
            String fixedTtlContent = com.ontomind.common.util.TtlSyntaxFixer.fixAll(ttlContent);
            Files.writeString(Paths.get(ttlPath), fixedTtlContent, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("TTL 文件写入失败", e);
        }

        // 更新统计
        updateCounts(ontology);

        // 重新校验，返回修复后的结果
        OntologyConsistencyChecker.ConsistencyCheckResult afterFix =
                ontologyConsistencyChecker.checkOntologyConsistency(ontology, refreshedObjTypes, refreshedLinkTypes);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fixed", true);
        result.put("fixCount", fixDetails.size());
        result.put("skippedCount", skippedErrors.size());
        result.put("fixDetails", fixDetails);
        result.put("skippedErrors", skippedErrors);
        result.put("ttlContent", ttlContent);
        result.put("afterValidation", Map.of(
            "valid", afterFix.isValid(),
            "errors", afterFix.getErrors(),
            "warnings", afterFix.getWarnings(),
            "layers", afterFix.getLayers()
        ));

        log.info("本体自动修复完成: {} ({}), 修复 {} 项, 跳过 {} 项",
                ontology.getName(), id, fixDetails.size(), skippedErrors.size());

        return result;
    }

    @Override
    @Transactional
    public Map<String, Object> autoFix(String id, List<Integer> selectedErrorIndices, List<Integer> selectedWarningIndices) {
        Ontology ontology = getById(id);
        List<ObjectType> objectTypes = objectTypeRepository.findByOntologyId(id);
        List<LinkType> linkTypes = linkTypeRepository.findByOntologyId(id);

        // 先执行校验获取完整错误和警告列表
        OntologyConsistencyChecker.ConsistencyCheckResult checkResult =
                ontologyConsistencyChecker.checkOntologyConsistency(ontology, objectTypes, linkTypes);
        List<String> allErrors = checkResult.getErrors();
        List<String> allWarnings = checkResult.getWarnings();

        // 过滤出用户选择的错误
        List<String> selectedErrors = new ArrayList<>();
        if (selectedErrorIndices != null) {
            for (Integer idx : selectedErrorIndices) {
                if (idx != null && idx >= 0 && idx < allErrors.size()) {
                    selectedErrors.add(allErrors.get(idx));
                }
            }
        }

        // 过滤出用户选择的警告
        List<String> selectedWarnings = new ArrayList<>();
        if (selectedWarningIndices != null) {
            for (Integer idx : selectedWarningIndices) {
                if (idx != null && idx >= 0 && idx < allWarnings.size()) {
                    selectedWarnings.add(allWarnings.get(idx));
                }
            }
        }

        if (selectedErrors.isEmpty() && selectedWarnings.isEmpty()) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("fixed", false);
            result.put("message", "没有需要修复的错误或警告");
            return result;
        }

        List<String> fixDetails = new ArrayList<>();
        List<String> skippedErrors = new ArrayList<>();
        List<String> skippedWarnings = new ArrayList<>();

        // 将 IRI → ObjectType / LinkType 建索引，方便后续查找
        Map<String, ObjectType> iriToObjType = new HashMap<>();
        Map<String, List<ObjectType>> iriToObjTypes = new LinkedHashMap<>();
        for (ObjectType ot : objectTypes) {
            if (ot.getIri() != null) {
                iriToObjType.put(ot.getIri(), ot);
                iriToObjTypes.computeIfAbsent(ot.getIri(), k -> new ArrayList<>()).add(ot);
            }
        }
        Map<String, List<LinkType>> iriToLinkTypes = new LinkedHashMap<>();
        Map<String, LinkType> iriToLinkType = new HashMap<>();
        for (LinkType lt : linkTypes) {
            if (lt.getIri() != null) {
                iriToLinkTypes.computeIfAbsent(lt.getIri(), k -> new ArrayList<>()).add(lt);
                iriToLinkType.put(lt.getIri(), lt);
            }
        }
        // 通过 label 查找 ObjectType / LinkType
        Map<String, ObjectType> labelToObjType = new HashMap<>();
        for (ObjectType ot : objectTypes) {
            if (ot.getLabel() != null) {
                labelToObjType.put(ot.getLabel(), ot);
            }
        }
        Map<String, LinkType> labelToLinkType = new HashMap<>();
        for (LinkType lt : linkTypes) {
            if (lt.getLabel() != null) {
                labelToLinkType.put(lt.getLabel(), lt);
            }
        }

        // ========== 处理错误（原有逻辑） ==========
        for (String error : selectedErrors) {
            boolean fixed = fixError(error, objectTypes, linkTypes, iriToObjTypes, iriToObjType, iriToLinkTypes, iriToLinkType, labelToObjType, labelToLinkType, fixDetails, ontology);
            if (!fixed) {
                skippedErrors.add(error.split("→")[0].trim());
            }
        }

        // ========== 处理警告（新增逻辑） ==========
        for (String warning : selectedWarnings) {
            boolean fixed = fixWarning(warning, objectTypes, linkTypes, iriToObjTypes, iriToObjType, iriToLinkTypes, iriToLinkType, labelToObjType, labelToLinkType, fixDetails);
            if (!fixed) {
                skippedWarnings.add(warning.split("→")[0].trim());
            }
        }

        // 修复后重新生成 TTL 文件
        List<ObjectType> refreshedObjTypes = objectTypeRepository.findByOntologyId(id);
        List<LinkType> refreshedLinkTypes = linkTypeRepository.findByOntologyId(id);

        // 重新生成 TTL 内容
        String ttlContent = regenerateTtlContent(ontology, refreshedObjTypes, refreshedLinkTypes);

        // 保存 TTL 文件
        String ttlPath;
        if (ontology.getTtlPath() != null && !ontology.getTtlPath().isBlank()) {
            ttlPath = ontology.getTtlPath();
        } else {
            ttlPath = storageBaseDir + "/ttl/" + id + ".ttl";
            ontology.setTtlPath(ttlPath);
            ontologyRepository.save(ontology);
        }
        try {
            Files.createDirectories(Paths.get(ttlPath).getParent());
            // 修复TTL语法（中文IRI、SWRL语法等），确保Protégé/OWL API可正确识别
            String fixedTtlContent = com.ontomind.common.util.TtlSyntaxFixer.fixAll(ttlContent);
            Files.writeString(Paths.get(ttlPath), fixedTtlContent, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("TTL 文件写入失败", e);
        }

        // 更新统计
        updateCounts(ontology);

        // 重新校验，返回修复后的结果
        OntologyConsistencyChecker.ConsistencyCheckResult afterFix =
                ontologyConsistencyChecker.checkOntologyConsistency(ontology, refreshedObjTypes, refreshedLinkTypes);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fixed", true);
        result.put("fixCount", fixDetails.size());
        result.put("skippedCount", skippedErrors.size() + skippedWarnings.size());
        result.put("fixDetails", fixDetails);
        result.put("skippedErrors", skippedErrors);
        result.put("skippedWarnings", skippedWarnings);
        result.put("ttlContent", ttlContent);
        result.put("afterValidation", Map.of(
            "valid", afterFix.isValid(),
            "errors", afterFix.getErrors(),
            "warnings", afterFix.getWarnings(),
            "layers", afterFix.getLayers()
        ));

        log.info("本体自动修复完成: {} ({}), 修复 {} 项, 跳过错误 {} 项, 跳过警告 {} 项",
                ontology.getName(), id, fixDetails.size(), skippedErrors.size(), skippedWarnings.size());

        return result;
    }

    /**
     * 修复单个错误
     */
    private boolean fixError(String error, List<ObjectType> objectTypes, List<LinkType> linkTypes,
                             Map<String, List<ObjectType>> iriToObjTypes, Map<String, ObjectType> iriToObjType,
                             Map<String, List<LinkType>> iriToLinkTypes, Map<String, LinkType> iriToLinkType,
                             Map<String, ObjectType> labelToObjType, Map<String, LinkType> labelToLinkType,
                             List<String> fixDetails, Ontology ontology) {
        boolean fixed = false;

        // === 1. 对象类型缺少标签 ===
        if (error.contains("对象类型缺少标签") && error.contains("[IRI:")) {
            int iriStart = error.indexOf("[IRI:") + 5;
            int iriEnd = error.indexOf("]", iriStart);
            if (iriEnd > iriStart) {
                String iri = error.substring(iriStart, iriEnd).trim();
                List<ObjectType> matched = iriToObjTypes.getOrDefault(iri, List.of());
                for (ObjectType ot : matched) {
                    String autoLabel = extractLabelFromIri(iri);
                    ot.setLabel(autoLabel);
                    objectTypeRepository.save(ot);
                    fixDetails.add("[错误] 已为对象类型 [" + iri + "] 自动补充标签: \"" + autoLabel + "\"");
                    fixed = true;
                }
            }
        }

        // === 2. 对象类型缺少 IRI ===
        if (!fixed && error.contains("对象类型缺少 IRI") && error.contains("[Label:")) {
            int labelStart = error.indexOf("[Label:") + 7;
            int labelEnd = error.indexOf("]", labelStart);
            if (labelEnd > labelStart) {
                String label = error.substring(labelStart, labelEnd).trim();
                ObjectType ot = labelToObjType.get(label);
                if (ot != null) {
                    String autoIri = "http://ontomind.org/ontology#" + label.replaceAll("[\\s/]+", "_");
                    ot.setIri(autoIri);
                    objectTypeRepository.save(ot);
                    fixDetails.add("[错误] 已为对象类型 [\"" + label + "\"] 自动生成 IRI: " + autoIri);
                    fixed = true;
                }
            }
        }

        // === 3. 关联类型缺少标签 ===
        if (!fixed && error.contains("关联类型缺少标签") && error.contains("[IRI:")) {
            int iriStart = error.indexOf("[IRI:") + 5;
            int iriEnd = error.indexOf("]", iriStart);
            if (iriEnd > iriStart) {
                String iri = error.substring(iriStart, iriEnd).trim();
                List<LinkType> matched = iriToLinkTypes.getOrDefault(iri, List.of());
                for (LinkType lt : matched) {
                    String autoLabel = extractLabelFromIri(iri);
                    lt.setLabel(autoLabel);
                    linkTypeRepository.save(lt);
                    fixDetails.add("[错误] 已为关联类型 [" + iri + "] 自动补充标签: \"" + autoLabel + "\"");
                    fixed = true;
                }
            }
        }

        // === 4. 关联类型缺少 IRI ===
        if (!fixed && error.contains("关联类型缺少 IRI") && error.contains("[Label:")) {
            int labelStart = error.indexOf("[Label:") + 7;
            int labelEnd = error.indexOf("]", labelStart);
            if (labelEnd > labelStart) {
                String label = error.substring(labelStart, labelEnd).trim();
                LinkType lt = labelToLinkType.get(label);
                if (lt != null) {
                    String autoIri = "http://ontomind.org/ontology#" + label.replaceAll("[\\s/]+", "_");
                    lt.setIri(autoIri);
                    linkTypeRepository.save(lt);
                    fixDetails.add("[错误] 已为关联类型 [\"" + label + "\"] 自动生成 IRI: " + autoIri);
                    fixed = true;
                }
            }
        }

        // === 5. 关联类型的定义域类不存在 ===
        if (!fixed && error.contains("定义域类不存在:")) {
            int labelStart = error.indexOf("[") + 1;
            int labelEnd = error.indexOf("]", labelStart);
            String linkLabel = labelEnd > labelStart ? error.substring(labelStart, labelEnd).trim() : "";
            int uriStart = error.indexOf("定义域类不存在:") + 8;
            String uri = error.substring(uriStart).split("→")[0].trim();
            for (LinkType lt : linkTypes) {
                if (!linkLabel.isEmpty() && linkLabel.equals(lt.getLabel()) && uri.equals(lt.getSourceType())) {
                    lt.setSourceType(null);
                    linkTypeRepository.save(lt);
                    fixDetails.add("[错误] 已清除关联类型 [\"" + linkLabel + "\"] 的无效定义域引用: " + uri);
                    fixed = true;
                    break;
                }
            }
        }

        // === 6. 关联类型的值域类不存在 ===
        if (!fixed && error.contains("值域类不存在:")) {
            int labelStart = error.indexOf("[") + 1;
            int labelEnd = error.indexOf("]", labelStart);
            String linkLabel = labelEnd > labelStart ? error.substring(labelStart, labelEnd).trim() : "";
            int uriStart = error.indexOf("值域类不存在:") + 7;
            String uri = error.substring(uriStart).split("→")[0].trim();
            for (LinkType lt : linkTypes) {
                if (!linkLabel.isEmpty() && linkLabel.equals(lt.getLabel()) && uri.equals(lt.getTargetType())) {
                    lt.setTargetType(null);
                    linkTypeRepository.save(lt);
                    fixDetails.add("[错误] 已清除关联类型 [\"" + linkLabel + "\"] 的无效值域引用: " + uri);
                    fixed = true;
                    break;
                }
            }
        }

        // === 7. 对象类型的父类不存在 ===
        if (!fixed && error.contains("父类不存在:")) {
            int labelStart = error.indexOf("[") + 1;
            int labelEnd = error.indexOf("]", labelStart);
            String objLabel = labelEnd > labelStart ? error.substring(labelStart, labelEnd).trim() : "";
            int uriStart = error.indexOf("父类不存在:") + 6;
            String uri = error.substring(uriStart).split("→")[0].trim();
            for (ObjectType ot : objectTypes) {
                if (!objLabel.isEmpty() && objLabel.equals(ot.getLabel()) && uri.equals(ot.getParentIri())) {
                    ot.setParentIri(null);
                    objectTypeRepository.save(ot);
                    fixDetails.add("[错误] 已清除对象类型 [\"" + objLabel + "\"] 的无效父类引用: " + uri);
                    fixed = true;
                    break;
                }
            }
        }

        // === 8. 对象类型 IRI 重复 ===
        if (!fixed && error.contains("对象类型 IRI 重复:")) {
            int iriStart = error.indexOf("IRI 重复:") + 8;
            String iri = error.substring(iriStart).split("→")[0].trim();
            List<ObjectType> duplicates = iriToObjTypes.getOrDefault(iri, List.of());
            for (int i = 1; i < duplicates.size(); i++) {
                ObjectType dup = duplicates.get(i);
                String newIri = iri + "_" + (i + 1);
                dup.setIri(newIri);
                objectTypeRepository.save(dup);
                fixDetails.add("[错误] 已将重复的对象类型 IRI [" + iri + "] 重命名为: " + newIri);
                fixed = true;
            }
        }

        // === 9. 关联类型 IRI 重复 ===
        if (!fixed && error.contains("关联类型 IRI 重复:")) {
            int iriStart = error.indexOf("IRI 重复:") + 8;
            String iri = error.substring(iriStart).split("→")[0].trim();
            List<LinkType> duplicates = iriToLinkTypes.getOrDefault(iri, List.of());
            for (int i = 1; i < duplicates.size(); i++) {
                LinkType dup = duplicates.get(i);
                String newIri = iri + "_" + (i + 1);
                dup.setIri(newIri);
                linkTypeRepository.save(dup);
                fixDetails.add("[错误] 已将重复的关联类型 IRI [" + iri + "] 重命名为: " + newIri);
                fixed = true;
            }
        }

        // === 10. 循环继承 ===
        if (!fixed && error.contains("检测到循环继承")) {
            int pathStart = error.indexOf("涉及路径:");
            if (pathStart >= 0) {
                String pathStr = error.substring(pathStart + 5).split("→")[0].trim();
                String[] pathNodes = pathStr.split("\\s*→\\s*");
                if (pathNodes.length >= 2) {
                    String childIri = pathNodes[pathNodes.length - 1].trim();
                    for (ObjectType ot : objectTypes) {
                        if (childIri.equals(ot.getParentIri())) {
                            ot.setParentIri(null);
                            objectTypeRepository.save(ot);
                            fixDetails.add("[错误] 已打断循环继承：清除对象类型 [" + (ot.getLabel() != null ? ot.getLabel() : ot.getIri()) + "] 的父类引用 " + childIri);
                            fixed = true;
                            break;
                        }
                    }
                }
            }
        }

        // === 11. 本体缺少名称 ===
        if (!fixed && error.contains("本体缺少名称")) {
            ontology.setName("未命名本体_" + ontology.getId().substring(0, 8));
            ontologyRepository.save(ontology);
            fixDetails.add("[错误] 已为本体补充默认名称: " + ontology.getName());
            fixed = true;
        }

        return fixed;
    }

    /**
     * 修复单个警告
     */
    private boolean fixWarning(String warning, List<ObjectType> objectTypes, List<LinkType> linkTypes,
                               Map<String, List<ObjectType>> iriToObjTypes, Map<String, ObjectType> iriToObjType,
                               Map<String, List<LinkType>> iriToLinkTypes, Map<String, LinkType> iriToLinkType,
                               Map<String, ObjectType> labelToObjType, Map<String, LinkType> labelToLinkType,
                               List<String> fixDetails) {
        boolean fixed = false;

        // === 1. IRI在对象类型和关联类型中重复使用 ===
        if (warning.contains("IRI在对象类型和关联类型中重复使用:")) {
            int iriStart = warning.indexOf("重复使用:") + 5;
            String iri = warning.substring(iriStart).split("→")[0].trim();
            // 为关联类型的重复IRI添加后缀
            List<LinkType> matchedLinks = iriToLinkTypes.getOrDefault(iri, List.of());
            for (LinkType lt : matchedLinks) {
                String newIri = iri + "_property";
                lt.setIri(newIri);
                linkTypeRepository.save(lt);
                fixDetails.add("[警告] 已将关联类型的重复IRI [" + iri + "] 重命名为: " + newIri);
                fixed = true;
            }
        }

        // === 2. HermiT 推理引擎推断出类层次结构扩展 ===
        // 此类警告为信息性提示，无法自动修复，需用户手动确认
        if (!fixed && warning.contains("[HermiT] 推理引擎推断出类层次结构扩展")) {
            // 无法自动修复，跳过
            fixDetails.add("[警告] 类层次结构扩展为推理结果，需手动确认是否符合预期");
            fixed = false; // 标记为未修复，需要用户手动处理
        }

        // === 3. HermiT 推理统计 ===
        // 统计信息，无需修复
        if (!fixed && warning.contains("[HermiT] 推理统计:")) {
            // 信息性警告，无需修复
            fixDetails.add("[警告] 推理统计信息，无需修复");
            fixed = false; // 标记为未修复
        }

        // === 4. HermiT 推理检查失败 ===
        if (!fixed && warning.contains("HermiT 推理检查失败:")) {
            // 无法自动修复，需用户检查本体语法
            fixDetails.add("[警告] HermiT 推理检查失败，需检查本体语法或不兼容 OWL 2 DL 的构造");
            fixed = false; // 标记为未修复
        }

        // === 5. 本体没有定义任何对象类型 ===
        if (!fixed && warning.contains("本体没有定义任何对象类型")) {
            // 无法自动修复，需用户手动添加
            fixDetails.add("[警告] 需手动添加至少一个对象类型（类）");
            fixed = false;
        }

        // === 6. 本体没有定义任何关联类型 ===
        if (!fixed && warning.contains("本体没有定义任何关联类型")) {
            // 无法自动修复，需用户手动添加
            fixDetails.add("[警告] 需手动添加至少一个关联类型（属性）");
            fixed = false;
        }

        return fixed;
    }

    /**
     * 从 IRI 中提取有意义的标签
     */
    private String extractLabelFromIri(String iri) {
        if (iri == null || iri.isBlank()) return "UnknownClass";
        // 取最后一个 / 或 # 之后的部分
        int sep = Math.max(iri.lastIndexOf('/'), iri.lastIndexOf('#'));
        String localName = sep >= 0 ? iri.substring(sep + 1) : iri;
        // 驼峰转下划线再转空格，或下划线直接转空格
        String label = localName.replaceAll("_", " ").replaceAll("([a-z])([A-Z])", "$1 $2");
        return label.isBlank() ? "UnknownClass" : label;
    }

    /**
     * 根据数据库数据重新生成 TTL 内容（增量合并策略）
     * 如果原始 TTL 文件存在，在原始内容上增量更新，保留原始格式、顺序和注释
     * 如果不存在，从数据库数据全新生成
     */
    @SuppressWarnings("unchecked")
    private String regenerateTtlContent(Ontology ontology, List<ObjectType> objectTypes, List<LinkType> linkTypes) {
        // 如果存在原始 TTL 文件，使用增量合并
        if (ontology.getTtlPath() != null && !ontology.getTtlPath().isBlank()) {
            try {
                String originalTtl = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(ontology.getTtlPath())),
                        java.nio.charset.StandardCharsets.UTF_8);
                if (originalTtl != null && !originalTtl.isBlank()) {
                    return mergeTtlIncremental(originalTtl, ontology, objectTypes, linkTypes);
                }
            } catch (Exception e) {
                log.debug("读取原始 TTL 文件失败，将从数据库数据全新生成: {}", e.getMessage());
            }
        }
        return buildTtlFromScratch(ontology, objectTypes, linkTypes);
    }

    /**
     * 在原始 TTL 内容上增量合并数据库数据，保留原始格式、顺序和注释
     */
    private String mergeTtlIncremental(String originalTtl, Ontology ontology,
                                        List<ObjectType> objectTypes, List<LinkType> linkTypes) {
        List<String> originalLines = new ArrayList<>(Arrays.asList(originalTtl.split("\\n", -1)));

        // 用 Jena 解析获取完整的前缀映射
        java.util.Map<String, String> prefixMap = new java.util.LinkedHashMap<>();
        try {
            org.apache.jena.rdf.model.Model model = org.apache.jena.rdf.model.ModelFactory.createDefaultModel();
            model.read(new java.io.ByteArrayInputStream(originalTtl.getBytes(java.nio.charset.StandardCharsets.UTF_8)), null, "TURTLE");
            prefixMap.putAll(model.getNsPrefixMap());
        } catch (Exception e) {
            log.warn("Jena 解析原始 TTL 失败，回退到手动提取前缀: {}", e.getMessage());
            prefixMap = extractPrefixesManually(originalLines);
        }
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

        // 收集数据库中的数据属性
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
        java.util.Map<String, Integer> originalClassLines = new java.util.LinkedHashMap<>();
        java.util.Map<String, Integer> originalObjPropLines = new java.util.LinkedHashMap<>();
        java.util.Map<String, Integer> originalDataPropLines = new java.util.LinkedHashMap<>();
        int classSectionStart = -1, objPropSectionStart = -1, dataPropSectionStart = -1;

        for (int i = 0; i < originalLines.size(); i++) {
            String line = originalLines.get(i).trim();
            if (line.contains("owl:Class") && !line.startsWith("#") && !line.startsWith("@prefix")) {
                String iri = extractSubjectIri(line, prefixMap);
                if (iri != null) originalClassLines.put(iri, i);
            }
            if (line.contains("owl:ObjectProperty") && !line.startsWith("#") && !line.startsWith("@prefix")) {
                String iri = extractSubjectIri(line, prefixMap);
                if (iri != null) originalObjPropLines.put(iri, i);
            }
            if (line.contains("owl:DatatypeProperty") && !line.startsWith("#") && !line.startsWith("@prefix")) {
                String iri = extractSubjectIri(line, prefixMap);
                if (iri != null) originalDataPropLines.put(iri, i);
            }
            // 识别区块标记
            if (line.contains("# ===== 类定义 =====")) {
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
        // 需要新增的（在数据库中存在但原始 TTL 中不存在）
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
            markBlockLines(originalLines, originalClassLines.get(iri), linesToRemove);
        }
        for (String iri : removedObjPropIris) {
            markBlockLines(originalLines, originalObjPropLines.get(iri), linesToRemove);
        }
        for (String iri : removedDataPropIris) {
            markBlockLines(originalLines, originalDataPropLines.get(iri), linesToRemove);
        }

        // 需要更新的类/属性（IRI 存在于原始 TTL 和数据库中，内容可能有变化）
        java.util.Map<Integer, String> lineUpdates = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, ObjectType> entry : dbClassMap.entrySet()) {
            String iri = entry.getKey();
            if (originalClassLines.containsKey(iri)) {
                String newBlock = buildClassBlock(entry.getValue(), prefixMap);
                if (newBlock != null) {
                    int startLine = originalClassLines.get(iri);
                    int endLine = findBlockEndLine(originalLines, startLine);
                    for (int j = startLine; j <= endLine; j++) {
                        lineUpdates.put(j, null);
                    }
                    lineUpdates.put(startLine, newBlock);
                }
            }
        }
        for (java.util.Map.Entry<String, LinkType> entry : dbObjPropMap.entrySet()) {
            String iri = entry.getKey();
            if (originalObjPropLines.containsKey(iri)) {
                String newBlock = buildObjPropBlock(entry.getValue(), prefixMap);
                if (newBlock != null) {
                    int startLine = originalObjPropLines.get(iri);
                    int endLine = findBlockEndLine(originalLines, startLine);
                    for (int j = startLine; j <= endLine; j++) {
                        lineUpdates.put(j, null);
                    }
                    lineUpdates.put(startLine, newBlock);
                }
            }
        }
        for (java.util.Map.Entry<String, java.util.Map<String, String>> entry : dbDataPropMap.entrySet()) {
            String iri = entry.getKey();
            if (originalDataPropLines.containsKey(iri)) {
                String newBlock = buildDataPropBlock(entry.getValue(), prefixMap);
                if (newBlock != null) {
                    int startLine = originalDataPropLines.get(iri);
                    int endLine = findBlockEndLine(originalLines, startLine);
                    for (int j = startLine; j <= endLine; j++) {
                        lineUpdates.put(j, null);
                    }
                    lineUpdates.put(startLine, newBlock);
                }
            }
        }

        // ===== 生成最终 TTL =====
        StringBuilder result = new StringBuilder();
        java.util.Set<Integer> skipLines = new java.util.HashSet<>(linesToRemove);
        for (java.util.Map.Entry<Integer, String> entry : lineUpdates.entrySet()) {
            if (entry.getValue() == null) skipLines.add(entry.getKey());
        }

        for (int i = 0; i < originalLines.size(); i++) {
            if (skipLines.contains(i)) {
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
                if (!newClassIris.isEmpty() && objPropSectionStart < 0) {
                    for (String iri : newClassIris) {
                        result.append(buildClassBlock(dbClassMap.get(iri), prefixMap));
                    }
                }
                if (!newObjPropIris.isEmpty() && dataPropSectionStart < 0) {
                    for (String iri : newObjPropIris) {
                        result.append(buildObjPropBlock(dbObjPropMap.get(iri), prefixMap));
                    }
                }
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
     * 全新生成 TTL（无原始文件时使用）
     */
    @SuppressWarnings("unchecked")
    private String buildTtlFromScratch(Ontology ontology, List<ObjectType> objectTypes, List<LinkType> linkTypes) {
        String classPrefix = "http://ontomind.org/ontology#";
        for (ObjectType obj : objectTypes) {
            if (obj.getIri() != null && obj.getIri().contains("#")) {
                classPrefix = obj.getIri().substring(0, obj.getIri().lastIndexOf('#') + 1);
                break;
            }
        }

        java.util.Map<String, String> prefixMap = new java.util.LinkedHashMap<>();
        prefixMap.put("", classPrefix);
        prefixMap.put("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        prefixMap.put("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
        prefixMap.put("owl", "http://www.w3.org/2002/07/owl#");
        prefixMap.put("xsd", "http://www.w3.org/2001/XMLSchema#");

        StringBuilder ttl = new StringBuilder();
        ttl.append("@prefix : <").append(classPrefix).append("> .\n");
        ttl.append("@prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .\n");
        ttl.append("@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n");
        ttl.append("@prefix owl: <http://www.w3.org/2002/07/owl#> .\n");
        ttl.append("@prefix xsd: <http://www.w3.org/2001/XMLSchema#> .\n\n");
        ttl.append(":Ontology a owl:Ontology ;\n");
        ttl.append("    rdfs:label \"").append(ontology.getName() != null ? ontology.getName() : "OntoMind 本体").append("\" ;\n");
        ttl.append("    owl:versionInfo \"v").append(ontology.getVersion() != null ? ontology.getVersion() : "1.0.0").append("\" .\n\n");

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

    private void markBlockLines(List<String> lines, int startLine, java.util.Set<Integer> linesToRemove) {
        for (int j = startLine; j < lines.size(); j++) {
            linesToRemove.add(j);
            if (lines.get(j).trim().endsWith(".")) break;
        }
    }

    private int findBlockEndLine(List<String> lines, int startLine) {
        int endLine = startLine;
        for (int j = startLine; j < lines.size(); j++) {
            endLine = j;
            if (lines.get(j).trim().endsWith(".")) break;
        }
        return endLine;
    }

    private String extractSubjectIri(String line, java.util.Map<String, String> prefixMap) {
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("@prefix")) return null;
        String subject;
        if (trimmed.startsWith("<") && trimmed.contains(">")) {
            subject = trimmed.substring(1, trimmed.indexOf('>'));
        } else {
            int spaceIdx = trimmed.indexOf(' ');
            if (spaceIdx <= 0) return null;
            subject = trimmed.substring(0, spaceIdx);
        }
        if (subject.startsWith("<") && subject.endsWith(">")) {
            return subject.substring(1, subject.length() - 1);
        }
        int colonIdx = subject.indexOf(':');
        if (colonIdx > 0) {
            String prefix = subject.substring(0, colonIdx);
            String local = subject.substring(colonIdx + 1);
            String ns = prefixMap.get(prefix.isEmpty() ? "" : prefix);
            if (ns == null) {
                ns = prefixMap.get("");
                if (ns != null) return ns + local;
                return null;
            }
            return ns + local;
        }
        return null;
    }

    private String shortenIri(String fullIri, java.util.Map<String, String> prefixMap) {
        if (fullIri == null || fullIri.isBlank()) return ":Unknown";
        for (java.util.Map.Entry<String, String> entry : prefixMap.entrySet()) {
            String prefix = entry.getKey();
            String ns = entry.getValue();
            if (fullIri.startsWith(ns)) {
                String local = fullIri.substring(ns.length());
                return prefix.isEmpty() ? ":" + local : prefix + ":" + local;
            }
        }
        return "<" + fullIri + ">";
    }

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

    private String formatRangeValue(String range) {
        if (range == null || range.isBlank()) return "xsd:string";
        String trimmed = range.trim();
        if (trimmed.startsWith("<") && trimmed.endsWith(">")) return trimmed;
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return "<" + trimmed + ">";
        }
        return trimmed;
    }

    private java.util.Map<String, String> extractPrefixesManually(java.util.List<String> lines) {
        java.util.Map<String, String> prefixes = new java.util.LinkedHashMap<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("@prefix")) {
                try {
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
     * 从 TTL 文本中解析 DatatypeProperty 定义（保留原有数据属性）
     */
    private java.util.List<java.util.Map<String, String>> parseDatatypePropertiesFromTtl(String ttl) {
        java.util.List<java.util.Map<String, String>> result = new java.util.ArrayList<>();
        String[] lines = ttl.split("\\n");
        java.util.Map<String, String> currentProp = null;

        for (String line : lines) {
            String trimmed = line.trim();
            // 检测 DatatypeProperty 开始
            if (trimmed.contains("owl:DatatypeProperty")) {
                currentProp = new java.util.LinkedHashMap<>();
                // 提取 IRI
                String subject = trimmed.substring(0, trimmed.indexOf(" ")).trim();
                currentProp.put("iri", subject);
                // 提取 label
                if (trimmed.contains("rdfs:label")) {
                    int lblStart = trimmed.indexOf("\"", trimmed.indexOf("rdfs:label"));
                    int lblEnd = trimmed.indexOf("\"", lblStart + 1);
                    if (lblStart > 0 && lblEnd > lblStart) {
                        currentProp.put("label", trimmed.substring(lblStart + 1, lblEnd));
                    }
                }
            }
            if (currentProp != null) {
                if (trimmed.contains("rdfs:domain")) {
                    int domStart = trimmed.indexOf("rdfs:domain") + "rdfs:domain".length();
                    String dom = trimmed.substring(domStart).trim();
                    if (dom.endsWith(";")) dom = dom.substring(0, dom.length() - 1).trim();
                    if (dom.endsWith(".")) dom = dom.substring(0, dom.length() - 1).trim();
                    currentProp.put("domain", dom);
                }
                if (trimmed.contains("rdfs:range")) {
                    int rngStart = trimmed.indexOf("rdfs:range") + "rdfs:range".length();
                    String rng = trimmed.substring(rngStart).trim();
                    if (rng.endsWith(";")) rng = rng.substring(0, rng.length() - 1).trim();
                    if (rng.endsWith(".")) rng = rng.substring(0, rng.length() - 1).trim();
                    currentProp.put("range", rng);
                }
                // 三元组结束
                if (trimmed.endsWith(".")) {
                    if (currentProp.containsKey("iri")) {
                        result.add(currentProp);
                    }
                    currentProp = null;
                }
            }
        }
        return result;
    }
}
