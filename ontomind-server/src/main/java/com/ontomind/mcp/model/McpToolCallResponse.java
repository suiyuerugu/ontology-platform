package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * MCP 工具调用响应
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpToolCallResponse {
    /**
     * 响应内容列表（支持多部分内容）
     */
    private List<McpContent> content;

    /**
     * 是否为错误响应
     */
    private boolean isError;

    /**
     * 创建成功的文本响应
     */
    public static McpToolCallResponse success(String text) {
        return McpToolCallResponse.builder()
                .content(List.of(McpContent.text(text)))
                .isError(false)
                .build();
    }

    /**
     * 创建错误响应
     */
    public static McpToolCallResponse error(String errorMessage) {
        return McpToolCallResponse.builder()
                .content(List.of(McpContent.text(errorMessage)))
                .isError(true)
                .build();
    }
}
