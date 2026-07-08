package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * MCP 服务器能力声明
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpCapabilities {
    /**
     * 是否支持工具调用
     */
    private boolean tools;

    /**
     * 是否支持资源访问
     */
    private boolean resources;

    /**
     * 是否支持提示词模板
     */
    private boolean prompts;

    /**
     * 是否支持日志
     */
    private boolean logging;
}
