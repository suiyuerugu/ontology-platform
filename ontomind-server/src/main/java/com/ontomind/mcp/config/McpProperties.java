package com.ontomind.mcp.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * MCP 配置属性
 */
@Data
@Component
@ConfigurationProperties(prefix = "mcp")
public class McpProperties {

    /**
     * 服务器配置
     */
    private ServerConfig server = new ServerConfig();

    /**
     * 安全配置
     */
    private SecurityConfig security = new SecurityConfig();

    /**
     * 工具配置
     */
    private ToolsConfig tools = new ToolsConfig();

    @Data
    public static class ServerConfig {
        /**
         * 服务器名称
         */
        private String name = "ontomind-knowledge-base";

        /**
         * 服务器版本
         */
        private String version = "1.0.0";

        /**
         * 服务器描述
         */
        private String description = "OntoMind 本体知识库 MCP Server";

        /**
         * 协议版本
         */
        private String protocolVersion = "2024-11-05";
    }

    @Data
    public static class SecurityConfig {
        /**
         * 是否启用安全认证
         */
        private boolean enabled = false;

        /**
         * API Key（用于认证）
         */
        private String apiKey;

        /**
         * API Key Header 名称
         */
        private String headerName = "X-API-Key";

        /**
         * 允许的来源列表（CORS）
         */
        private List<String> allowedOrigins = List.of("*");
    }

    @Data
    public static class ToolsConfig {
        /**
         * 是否启用 SPARQL 查询工具
         */
        private boolean sparqlEnabled = true;

        /**
         * SPARQL 查询结果最大限制
         */
        private int sparqlMaxLimit = 1000;

        /**
         * 查询超时时间（毫秒）
         */
        private long queryTimeoutMs = 30000;

        /**
         * 禁用的工具列表
         */
        private List<String> disabledTools = List.of();
    }
}
