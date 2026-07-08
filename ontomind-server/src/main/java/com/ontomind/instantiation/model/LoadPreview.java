package com.ontomind.instantiation.model;

import lombok.*;

import java.util.List;

/**
 * 加载预览结果
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoadPreview {

    /** 各表行数统计 */
    private List<TableStats> tableStats;

    /** TTL本体Schema三元组数 */
    private long schemaTriples;

    /** TTL文件总三元组数（含Schema+个体+规则等） */
    private long ttlTotalTriples;

    /** TTL文件中本体个体数（owl:NamedIndividual） */
    private int ttlIndividuals;

    /** TTL文件中SWRL规则数（swrl:Imp） */
    private int swrlRuleCount;

    /** TTL文件中SWRL规则是否完整（有body和head） */
    private boolean swrlRulesComplete;

    /** TTL本体文件是否有效 */
    private boolean schemaLoaded;

    /** 预计生成的本体个体数量 */
    private int estimatedIndividuals;

    /** 预计生成的三元组条数（含Schema） */
    private long estimatedTriples;

    /** 预计数据量 */
    private String estimatedDataSize;

    /** 预计耗时(秒) */
    private int estimatedDurationSeconds;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TableStats {
        private String tableName;
        private String classLabel;
        private long totalRows;
        private int fieldMappings;
    }
}
