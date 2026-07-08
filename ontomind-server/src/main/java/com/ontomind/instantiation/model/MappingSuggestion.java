package com.ontomind.instantiation.model;

import lombok.*;

import java.util.List;

/**
 * 字段映射建议
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MappingSuggestion {

    /** 表名 */
    private String tableName;

    /** 本体类IRI */
    private String classIri;

    /** 本体类标签 */
    private String classLabel;

    /** 单个字段映射 */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FieldMapping {
        /** 数据库列名 */
        private String column;
        /** 数据库列类型 */
        private String columnType;
        /** 数据库列注释 */
        private String columnComment;

        /** 推荐的本体属性IRI */
        private String propertyIri;
        /** 推荐的本体属性标签 */
        private String propertyLabel;
        /** 推荐的数据类型 */
        private String dataType;
        /** 转换规则描述 */
        private String transformRule;
        /** 匹配置信度 0-1 */
        private double confidence;
        /** 置信度评估说明 */
        private String reason;

        /** 状态: suggested | confirmed | modified | removed */
        private String status;
    }

    /** 字段映射列表 */
    private List<FieldMapping> mappings;
}
