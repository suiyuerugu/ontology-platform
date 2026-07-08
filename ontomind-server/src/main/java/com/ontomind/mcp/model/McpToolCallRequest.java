package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * MCP 工具调用请求
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class McpToolCallRequest {
    /**
     * 要调用的工具名称
     */
    private String name;

    /**
     * 工具调用参数
     */
    private Map<String, Object> arguments;
}
