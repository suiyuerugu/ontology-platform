package com.ontomind.mcp.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * MCP 工具调用内容
 * 支持文本、图像、资源引用等多种内容类型
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class McpContent {
    /**
     * 内容类型：text, image, resource
     */
    private String type;

    /**
     * 文本内容（当 type 为 text 时使用）
     */
    private String text;

    /**
     * 图像数据（Base64，当 type 为 image 时使用）
     */
    private String data;

    /**
     * 图像 MIME 类型（如 image/png）
     */
    private String mimeType;

    /**
     * 资源 URI（当 type 为 resource 时使用）
     */
    private String uri;

    /**
     * 创建文本内容
     */
    public static McpContent text(String text) {
        return McpContent.builder()
                .type("text")
                .text(text)
                .build();
    }

    /**
     * 创建图像内容
     */
    public static McpContent image(String data, String mimeType) {
        return McpContent.builder()
                .type("image")
                .data(data)
                .mimeType(mimeType)
                .build();
    }

    /**
     * 创建资源引用
     */
    public static McpContent resource(String uri) {
        return McpContent.builder()
                .type("resource")
                .uri(uri)
                .build();
    }
}
