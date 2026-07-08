package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * MCP 工具列表响应
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpToolsListResponse {
    /**
     * 可用工具列表
     */
    private List<McpTool> tools;

    /**
     * 下一页游标（用于分页，可选）
     */
    private String nextCursor;
}
