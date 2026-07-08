package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * MCP 工具定义
 * 描述一个可被 AI 智能体调用的工具
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpTool {
    /**
     * 工具名称（唯一标识符）
     */
    private String name;

    /**
     * 工具描述（说明工具的功能和用途）
     */
    private String description;

    /**
     * 输入参数的 JSON Schema 定义
     */
    private Map<String, Object> inputSchema;
}
