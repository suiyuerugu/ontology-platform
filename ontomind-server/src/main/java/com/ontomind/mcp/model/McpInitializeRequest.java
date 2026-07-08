package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * MCP 初始化请求
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class McpInitializeRequest {
    /**
     * 客户端支持的协议版本
     */
    private String protocolVersion;

    /**
     * 客户端信息
     */
    private McpClientInfo clientInfo;

    /**
     * 客户端能力
     */
    private McpCapabilities capabilities;
}
