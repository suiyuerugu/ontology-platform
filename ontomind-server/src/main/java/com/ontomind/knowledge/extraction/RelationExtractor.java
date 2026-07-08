package com.ontomind.knowledge.extraction;

import com.ontomind.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 关系抽取器
 * 从文本中识别实体之间的关系
 */
@Slf4j
@Service
public class RelationExtractor {

    // 预定义的关系模式
    private static final List<RelationPattern> RELATION_PATTERNS = new ArrayList<>();

    static {
        // 雇佣关系
        RELATION_PATTERNS.add(new RelationPattern(
                "EMPLOYMENT",
                Pattern.compile("([\\u4e00-\\u9fa5]{2,4})\\s*(?:在|于)\\s*([\\u4e00-\\u9fa5]{2,10}(?:公司|集团|部门))\\s*(?:工作|任职|担任)"),
                "PERSON", "ORGANIZATION"
        ));

        // 所属关系
        RELATION_PATTERNS.add(new RelationPattern(
                "BELONGS_TO",
                Pattern.compile("([\\u4e00-\\u9fa5]{2,10}(?:公司|部门))\\s*(?:的|旗下)\\s*([\\u4e00-\\u9fa5]{2,10}(?:部门|团队|小组))"),
                "ORGANIZATION", "ORGANIZATION"
        ));

        // 位于关系
        RELATION_PATTERNS.add(new RelationPattern(
                "LOCATED_IN",
                Pattern.compile("([\\u4e00-\\u9fa5]{2,10}(?:公司|学校|医院))\\s*(?:位于|坐落于|在)\\s*([\\u4e00-\\u9fa5]{2,4}(?:市|省))"),
                "ORGANIZATION", "LOCATION"
        ));

        // 合作关系
        RELATION_PATTERNS.add(new RelationPattern(
                "COOPERATES_WITH",
                Pattern.compile("([\\u4e00-\\u9fa5]{2,10}(?:公司|机构))\\s*(?:与|和)\\s*([\\u4e00-\\u9fa5]{2,10}(?:公司|机构))\\s*(?:合作|协作|联合)"),
                "ORGANIZATION", "ORGANIZATION"
        ));

        // 使用关系
        RELATION_PATTERNS.add(new RelationPattern(
                "USES",
                Pattern.compile("([\\u4e00-\\u9fa5]{2,10})\\s*(?:使用|采用|应用)\\s*([A-Za-z0-9.]+(?:\\s+[0-9.]+)?)"),
                "ORGANIZATION", "PRODUCT"
        ));

        // 发布时间关系
        RELATION_PATTERNS.add(new RelationPattern(
                "PUBLISHED_AT",
                Pattern.compile("([\\u4e00-\\u9fa5]{2,10})\\s*(?:于|在)\\s*(\\d{4}年\\d{1,2}月\\d{1,2}日)\\s*(?:发布|发表|推出)"),
                "ORGANIZATION", "DATE"
        ));

        // 联系电话
        RELATION_PATTERNS.add(new RelationPattern(
                "HAS_PHONE",
                Pattern.compile("([\\u4e00-\\u9fa5]{2,10})\\s*(?:电话|联系方式)\\s*(?:为|是)?\\s*([+\\d-]{7,15})"),
                "ORGANIZATION", "PHONE"
        ));

        // 电子邮件联系
        RELATION_PATTERNS.add(new RelationPattern(
                "HAS_EMAIL",
                Pattern.compile("([\\u4e00-\\u9fa5]{2,10})\\s*(?:邮箱|电子邮件)\\s*(?:为|是)?\\s*([a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,})"),
                "PERSON", "EMAIL"
        ));

        // 网站链接
        RELATION_PATTERNS.add(new RelationPattern(
                "HAS_WEBSITE",
                Pattern.compile("([\\u4e00-\\u9fa5]{2,10})\\s*(?:网站|官网)\\s*(?:为|是)?\\s*(https?://[\\w.-]+(?:/\\S*)?)"),
                "ORGANIZATION", "URL"
        ));

        // 拥有关系
        RELATION_PATTERNS.add(new RelationPattern(
                "OWNS",
                Pattern.compile("([\\u4e00-\\u9fa5]{2,10})\\s*(?:拥有|持有|占有)\\s*([\\u4e00-\\u9fa5]{2,10})"),
                "PERSON", "ORGANIZATION"
        ));
    }

    /**
     * 从文档解析结果中抽取关系
     */
    public List<KnowledgeExtractionPipeline.Relation> extractRelations(
            KnowledgeExtractionPipeline.DocumentParseResult parseResult,
            List<KnowledgeExtractionPipeline.Entity> entities) {

        try {
            log.debug("开始抽取关系，实体数: {}", entities.size());

            List<KnowledgeExtractionPipeline.Relation> relations = new ArrayList<>();

            // 从每个段落中抽取关系
            if (parseResult.getParagraphs() != null) {
                for (String paragraph : parseResult.getParagraphs()) {
                    relations.addAll(extractRelationsFromText(paragraph, entities));
                }
            }

            // 如果段落为空，从完整文本中抽取
            if (relations.isEmpty() && parseResult.getText() != null) {
                relations.addAll(extractRelationsFromText(parseResult.getText(), entities));
            }

            // 使用共现分析发现隐式关系
            relations.addAll(extractCooccurrenceRelations(entities, parseResult));

            log.debug("关系抽取完成: {}", relations.size());
            return relations;

        } catch (Exception e) {
            log.error("关系抽取失败", e);
            throw new BusinessException("关系抽取失败: " + e.getMessage());
        }
    }

    /**
     * 从文本中抽取关系
     */
    public List<KnowledgeExtractionPipeline.Relation> extractRelationsFromText(
            String text,
            List<KnowledgeExtractionPipeline.Entity> entities) {

        List<KnowledgeExtractionPipeline.Relation> relations = new ArrayList<>();

        if (text == null || text.trim().isEmpty() || entities.isEmpty()) {
            return relations;
        }

        // 使用模式匹配抽取关系
        for (RelationPattern pattern : RELATION_PATTERNS) {
            Matcher matcher = pattern.pattern.matcher(text);
            while (matcher.find()) {
                String sourceText = matcher.group(1);
                String targetText = matcher.group(2);

                // 查找匹配的实体
                KnowledgeExtractionPipeline.Entity sourceEntity = findMatchingEntity(sourceText, entities, pattern.sourceType);
                KnowledgeExtractionPipeline.Entity targetEntity = findMatchingEntity(targetText, entities, pattern.targetType);

                if (sourceEntity != null && targetEntity != null) {
                    // 获取上下文
                    int start = Math.max(0, matcher.start() - 50);
                    int end = Math.min(text.length(), matcher.end() + 50);
                    String context = text.substring(start, end);

                    // 创建关系
                    KnowledgeExtractionPipeline.Relation relation = createRelation(
                            pattern.relationType, sourceEntity, targetEntity, context);

                    relations.add(relation);
                }
            }
        }

        return relations;
    }

    /**
     * 使用共现分析抽取关系
     */
    private List<KnowledgeExtractionPipeline.Relation> extractCooccurrenceRelations(
            List<KnowledgeExtractionPipeline.Entity> entities,
            KnowledgeExtractionPipeline.DocumentParseResult parseResult) {

        List<KnowledgeExtractionPipeline.Relation> relations = new ArrayList<>();

        if (parseResult.getParagraphs() == null || entities.size() < 2) {
            return relations;
        }

        // 在同一个段落中出现的实体可能有关联
        for (String paragraph : parseResult.getParagraphs()) {
            List<KnowledgeExtractionPipeline.Entity> paragraphEntities = findEntitiesInText(paragraph, entities);

            if (paragraphEntities.size() >= 2) {
                // 为每对实体创建共现关系
                for (int i = 0; i < paragraphEntities.size(); i++) {
                    for (int j = i + 1; j < paragraphEntities.size(); j++) {
                        KnowledgeExtractionPipeline.Relation relation = createCooccurrenceRelation(
                                paragraphEntities.get(i), paragraphEntities.get(j), paragraph);
                        relations.add(relation);
                    }
                }
            }
        }

        return relations;
    }

    /**
     * 查找文本中的实体
     */
    private List<KnowledgeExtractionPipeline.Entity> findEntitiesInText(
            String text,
            List<KnowledgeExtractionPipeline.Entity> entities) {

        List<KnowledgeExtractionPipeline.Entity> foundEntities = new ArrayList<>();

        for (KnowledgeExtractionPipeline.Entity entity : entities) {
            if (text.contains(entity.getName())) {
                foundEntities.add(entity);
            }
        }

        return foundEntities;
    }

    /**
     * 查找匹配的实体
     */
    private KnowledgeExtractionPipeline.Entity findMatchingEntity(
            String text,
            List<KnowledgeExtractionPipeline.Entity> entities,
            String expectedType) {

        // 首先尝试精确匹配
        for (KnowledgeExtractionPipeline.Entity entity : entities) {
            if (entity.getName().equals(text) &&
                    (expectedType == null || expectedType.equals(entity.getType()))) {
                return entity;
            }
        }

        // 尝试包含匹配
        for (KnowledgeExtractionPipeline.Entity entity : entities) {
            if (text.contains(entity.getName()) &&
                    (expectedType == null || expectedType.equals(entity.getType()))) {
                return entity;
            }
        }

        // 如果找不到，返回null
        return null;
    }

    /**
     * 创建关系
     */
    private KnowledgeExtractionPipeline.Relation createRelation(
            String relationType,
            KnowledgeExtractionPipeline.Entity source,
            KnowledgeExtractionPipeline.Entity target,
            String context) {

        String description = generateRelationDescription(relationType, source, target);
        double confidence = calculateRelationConfidence(relationType, source, target, context);

        return KnowledgeExtractionPipeline.Relation.builder()
                .id(UUID.randomUUID().toString())
                .type(relationType)
                .source(source)
                .target(target)
                .description(description)
                .confidence(confidence)
                .context(context)
                .build();
    }

    /**
     * 创建共现关系
     */
    private KnowledgeExtractionPipeline.Relation createCooccurrenceRelation(
            KnowledgeExtractionPipeline.Entity source,
            KnowledgeExtractionPipeline.Entity target,
            String context) {

        // 根据实体类型推断关系类型
        String relationType = inferRelationTypeFromEntities(source, target);
        String description = source.getName() + " 与 " + target.getName() + " 在文中同时出现";

        // 共现关系的置信度较低
        double confidence = 0.3;

        return KnowledgeExtractionPipeline.Relation.builder()
                .id(UUID.randomUUID().toString())
                .type(relationType)
                .source(source)
                .target(target)
                .description(description)
                .confidence(confidence)
                .context(context)
                .build();
    }

    /**
     * 根据实体类型推断关系类型
     */
    private String inferRelationTypeFromEntities(
            KnowledgeExtractionPipeline.Entity source,
            KnowledgeExtractionPipeline.Entity target) {

        String sourceType = source.getType();
        String targetType = target.getType();

        // 根据实体类型组合推断关系类型
        if ("PERSON".equals(sourceType) && "ORGANIZATION".equals(targetType)) {
            return "ASSOCIATED_WITH";
        } else if ("ORGANIZATION".equals(sourceType) && "LOCATION".equals(targetType)) {
            return "LOCATED_IN";
        } else if ("PERSON".equals(sourceType) && "PERSON".equals(targetType)) {
            return "RELATED_TO";
        } else if ("ORGANIZATION".equals(sourceType) && "PRODUCT".equals(targetType)) {
            return "PRODUCES";
        } else {
            return "RELATED_TO";
        }
    }

    /**
     * 生成关系描述
     */
    private String generateRelationDescription(
            String relationType,
            KnowledgeExtractionPipeline.Entity source,
            KnowledgeExtractionPipeline.Entity target) {

        Map<String, String> relationTemplates = new HashMap<>();
        relationTemplates.put("EMPLOYMENT", "%s 在 %s 工作");
        relationTemplates.put("BELONGS_TO", "%s 属于 %s");
        relationTemplates.put("LOCATED_IN", "%s 位于 %s");
        relationTemplates.put("COOPERATES_WITH", "%s 与 %s 合作");
        relationTemplates.put("USES", "%s 使用 %s");
        relationTemplates.put("PUBLISHED_AT", "%s 于 %s 发布");
        relationTemplates.put("HAS_PHONE", "%s 的电话是 %s");
        relationTemplates.put("HAS_EMAIL", "%s 的邮箱是 %s");
        relationTemplates.put("HAS_WEBSITE", "%s 的网站是 %s");
        relationTemplates.put("OWNS", "%s 拥有 %s");
        relationTemplates.put("ASSOCIATED_WITH", "%s 与 %s 关联");
        relationTemplates.put("RELATED_TO", "%s 与 %s 相关");
        relationTemplates.put("PRODUCES", "%s 生产 %s");

        String template = relationTemplates.getOrDefault(relationType, "%s 与 %s 存在关系");
        return String.format(template, source.getName(), target.getName());
    }

    /**
     * 计算关系置信度
     */
    private double calculateRelationConfidence(
            String relationType,
            KnowledgeExtractionPipeline.Entity source,
            KnowledgeExtractionPipeline.Entity target,
            String context) {

        double baseConfidence = 0.7;

        // 根据关系类型调整
        switch (relationType) {
            case "EMPLOYMENT":
            case "BELONGS_TO":
            case "LOCATED_IN":
                baseConfidence = 0.8;
                break;
            case "HAS_PHONE":
            case "HAS_EMAIL":
            case "HAS_WEBSITE":
                baseConfidence = 0.9; // 这些关系通常很明确
                break;
            case "COOPERATES_WITH":
            case "OWNS":
                baseConfidence = 0.75;
                break;
        }

        // 考虑实体置信度
        baseConfidence *= (source.getConfidence() + target.getConfidence()) / 2.0;

        // 考虑上下文长度（更长的上下文可能提供更多证据）
        if (context != null && context.length() > 100) {
            baseConfidence *= 1.1;
        } else if (context != null && context.length() < 30) {
            baseConfidence *= 0.9;
        }

        return Math.min(baseConfidence, 1.0);
    }

    /**
     * 添加自定义关系模式
     */
    public void addRelationPattern(String relationType, String pattern,
                                   String sourceType, String targetType) {
        try {
            Pattern compiledPattern = Pattern.compile(pattern);
            RELATION_PATTERNS.add(new RelationPattern(
                    relationType, compiledPattern, sourceType, targetType));
            log.info("添加关系模式: {} -> {} -> {}", sourceType, relationType, targetType);
        } catch (Exception e) {
            log.error("无效的正则表达式: {}", pattern, e);
            throw new BusinessException("无效的正则表达式: " + pattern);
        }
    }

    /**
     * 获取支持的关系类型
     */
    public List<String> getSupportedRelationTypes() {
        List<String> types = new ArrayList<>();
        for (RelationPattern pattern : RELATION_PATTERNS) {
            types.add(pattern.relationType);
        }
        return types;
    }

    /**
     * 关系模式定义
     */
    private static class RelationPattern {
        final String relationType;
        final Pattern pattern;
        final String sourceType;
        final String targetType;

        RelationPattern(String relationType, Pattern pattern,
                        String sourceType, String targetType) {
            this.relationType = relationType;
            this.pattern = pattern;
            this.sourceType = sourceType;
            this.targetType = targetType;
        }
    }
}