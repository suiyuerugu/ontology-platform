package com.ontomind.instantiation.model;

import lombok.*;

import java.util.List;

/**
 * 加载结果
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoadResult {

    private boolean success;
    private String message;

    /** 实际加载行数 */
    private int loadedRows;

    /** 生成的个体数（仅来自DB映射） */
    private int generatedIndividuals;

    /** TTL本体中已加载的个体数 */
    private int ttlIndividuals;

    /** 总个体数（TTL个体 + DB映射生成个体） */
    private int totalIndividuals;

    /** 本体类数量 */
    private int classCount;

    /** SWRL规则数量（从TDB2加载） */
    private int swrlRuleCount;

    /** 生成的三元组数 */
    private long generatedTriples;

    /** 跳过的行数 */
    private int skippedRows;

    /** 错误记录数 */
    private int errorCount;

    /** 耗时(毫秒) */
    private long durationMs;

    /** 错误详情 */
    private List<LoadError> errors;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LoadError {
        private int rowIndex;
        private String tableName;
        private String columnName;
        private String error;
        private String detail;
    }
}
