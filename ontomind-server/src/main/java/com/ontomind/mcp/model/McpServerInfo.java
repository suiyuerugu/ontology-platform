package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * MCP 服务器信息
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpServerInfo {
    /**
     * 服务器名称
     */
    private String name;

    /**
     * 服务器版本
     */
    private String version;

    /**
     * 服务器描述
     */
    private String description;
}
