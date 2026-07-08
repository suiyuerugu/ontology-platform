package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * MCP 客户端信息
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpClientInfo {
    /**
     * 客户端名称
     */
    private String name;

    /**
     * 客户端版本
     */
    private String version;
}
