package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * MCP 资源读取响应
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpResourceReadResponse {
    /**
     * 资源内容列表
     */
    private List<McpContent> contents;

    /**
     * 资源 MIME 类型
     */
    private String mimeType;
}