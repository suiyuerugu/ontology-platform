package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * MCP 资源列表响应
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpResourcesListResponse {
    /**
     * 可用资源列表
     */
    private List<McpResource> resources;

    /**
     * 下一页游标（用于分页，可选）
     */
    private String nextCursor;
}