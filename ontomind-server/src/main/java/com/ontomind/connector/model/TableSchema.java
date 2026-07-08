package com.ontomind.connector.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 表结构 Schema DTO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TableSchema {

    /** 表名 */
    private String tableName;

    /** 列信息 */
    private List<ColumnSchema> columns;

    /** 主键 */
    private List<String> primaryKey;

    /** 外键 */
    private List<ForeignKeySchema> foreignKeys;

    /** 虚拟表ID（用于文件上传生成的虚拟表） */
    private String virtualTableId;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ColumnSchema {
        private String name;
        private String type;
        private boolean nullable;
        private String comment;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ForeignKeySchema {
        private String column;
        private String targetTable;
        private String targetColumn;
    }
}
