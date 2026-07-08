package com.ontomind.knowledge.extraction;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 实体抽取器
 * 从文本中识别和抽取命名实体
 * 暂时简化实现
 */
@Slf4j
@Service
public class EntityExtractor {

    /**
     * 从文本中抽取实体
     */
    public List<KnowledgeExtractionPipeline.Entity> extractEntitiesFromText(String text) {
        // 简化实现
        List<KnowledgeExtractionPipeline.Entity> entities = new ArrayList<>();
        if (text != null && !text.trim().isEmpty()) {
            // 添加模拟实体
            entities.add(new KnowledgeExtractionPipeline.Entity("模拟实体", "PERSON", 0.9));
        }
        return entities;
    }
}