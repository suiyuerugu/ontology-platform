package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * MCP 初始化响应
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpInitializeResponse {
    /**
     * 服务器支持的协议版本
     */
    private String protocolVersion;

    /**
     * 服务器能力
     */
    private McpCapabilities capabilities;

    /**
     * 服务器信息
     */
    private McpServerInfo serverInfo;

    /**
     * 服务器使用说明（可选）
     */
    private String instructions;
}
