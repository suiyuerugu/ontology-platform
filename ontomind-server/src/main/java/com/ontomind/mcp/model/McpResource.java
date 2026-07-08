package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * MCP 资源定义
 * 描述一个可被 AI 智能体访问的资源
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpResource {
    /**
     * 资源 URI（唯一标识符）
     */
    private String uri;

    /**
     * 资源名称
     */
    private String name;

    /**
     * 资源描述
     */
    private String description;

    /**
     * 资源 MIME 类型
     */
    private String mimeType;
}