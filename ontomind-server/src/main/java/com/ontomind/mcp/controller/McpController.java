package com.ontomind.mcp.controller;

import com.ontomind.mcp.model.*;
import com.ontomind.mcp.service.McpResourceService;
import com.ontomind.mcp.service.McpToolService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * MCP (Model Context Protocol) Server Endpoint
 * 为 Hermes 等智能体提供标准化工具调用接口
 *
 * 协议版本: 2024-11-05
 */
@Slf4j
@RestController
@RequestMapping("/mcp")
@RequiredArgsConstructor
public class McpController {

    private final McpToolService toolService;
    private final McpResourceService resourceService;
    private final ExecutorService executor = Executors.newCachedThreadPool();

    private static final String PROTOCOL_VERSION = "2024-11-05";

    /**
     * MCP 初始化握手
     * 客户端连接后首先调用此端点进行协议协商
     *
     * @param request 初始化请求
     * @return 服务器信息和能力声明
     */
    @PostMapping("/initialize")
    public ResponseEntity<McpInitializeResponse> initialize(@RequestBody McpInitializeRequest request) {
        log.info("MCP 初始化请求: client={}, protocolVersion={}",
                request.getClientInfo() != null ? request.getClientInfo().getName() : "unknown",
                request.getProtocolVersion());

        McpInitializeResponse response = McpInitializeResponse.builder()
                .protocolVersion(PROTOCOL_VERSION)
                .capabilities(McpCapabilities.builder()
                        .tools(true)
                        .resources(true)
                        .prompts(false)
                        .logging(true)
                        .build())
                .serverInfo(McpServerInfo.builder()
                        .name("ontomind-knowledge-base")
                        .version("1.0.0")
                        .description("OntoMind 本体知识库 MCP Server - 提供 Jena/SPARQL 查询能力")
                        .build())
                .instructions("""
                        # OntoMind 本体知识库

                        这是一个 MCP 服务器，提供对 OntoMind 本体知识库的访问能力。

                        ## 可用功能

                        - **工具调用**: 执行 SPARQL 查询、获取本体结构、搜索概念等
                        - **资源访问**: 读取本体数据、访问 SPARQL 端点

                        ## 快速开始

                        1. 使用 `list_ontologies` 工具查看可用本体
                        2. 使用 `get_ontology_schema` 获取本体结构
                        3. 使用 `sparql_query` 执行查询

                        ## 注意事项

                        - 所有查询都是只读的，不会修改知识库数据
                        - SPARQL 查询结果限制在 1000 条以内
                        """)
                .build();

        return ResponseEntity.ok(response);
    }

    /**
     * Ping 端点 - 用于检查连接状态
     */
    @GetMapping("/ping")
    public ResponseEntity<Void> ping() {
        return ResponseEntity.ok().build();
    }

    // ==================== 工具相关端点 ====================

    /**
     * 列出所有可用工具
     *
     * @return 工具列表
     */
    @GetMapping("/tools/list")
    public ResponseEntity<McpToolsListResponse> listTools() {
        log.debug("MCP 工具列表请求");
        List<McpTool> tools = toolService.listTools();
        return ResponseEntity.ok(McpToolsListResponse.builder()
                .tools(tools)
                .build());
    }

    /**
     * 调用工具执行
     *
     * @param request 工具调用请求
     * @return 执行结果
     */
    @PostMapping("/tools/call")
    public ResponseEntity<McpToolCallResponse> callTool(@RequestBody McpToolCallRequest request) {
        log.info("MCP 工具调用: tool={}, args={}", request.getName(), request.getArguments());

        try {
            McpToolCallResponse response = toolService.callTool(request.getName(), request.getArguments());
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("MCP 工具调用失败: {}", e.getMessage(), e);
            return ResponseEntity.ok(McpToolCallResponse.error("工具调用失败: " + e.getMessage()));
        }
    }

    /**
     * SSE 流式工具调用（支持长时间执行的查询）
     *
     * @param request 工具调用请求
     * @return SSE 事件流
     */
    @PostMapping(value = "/tools/call-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter callToolStream(@RequestBody McpToolCallRequest request) {
        log.info("MCP 流式工具调用: tool={}", request.getName());

        SseEmitter emitter = new SseEmitter(300000L); // 5分钟超时

        executor.execute(() -> {
            try {
                // 发送开始事件
                emitter.send(SseEmitter.event()
                        .name("status")
                        .data("开始执行工具: " + request.getName()));

                // 执行工具
                McpToolCallResponse response = toolService.callTool(request.getName(), request.getArguments());

                // 发送结果事件
                emitter.send(SseEmitter.event()
                        .name("result")
                        .data(response));

                emitter.complete();
            } catch (Exception e) {
                log.error("流式工具调用失败", e);
                try {
                    emitter.send(SseEmitter.event()
                            .name("error")
                            .data(e.getMessage()));
                } catch (IOException ignored) {}
                emitter.completeWithError(e);
            }
        });

        return emitter;
    }

    // ==================== 资源相关端点 ====================

    /**
     * 列出所有可用资源
     *
     * @return 资源列表
     */
    @GetMapping("/resources/list")
    public ResponseEntity<McpResourcesListResponse> listResources() {
        log.debug("MCP 资源列表请求");
        List<McpResource> resources = resourceService.listResources();
        return ResponseEntity.ok(McpResourcesListResponse.builder()
                .resources(resources)
                .build());
    }

    /**
     * 读取资源内容
     *
     * @param uri 资源 URI
     * @return 资源内容
     */
    @GetMapping("/resources/read")
    public ResponseEntity<McpResourceReadResponse> readResource(@RequestParam String uri) {
        log.info("MCP 资源读取: uri={}", uri);
        McpResourceReadResponse response = resourceService.readResource(uri);
        return ResponseEntity.ok(response);
    }

    /**
     * 读取资源内容（POST 方式，支持较大的 URI）
     */
    @PostMapping("/resources/read")
    public ResponseEntity<McpResourceReadResponse> readResourcePost(@RequestBody ResourceReadRequest request) {
        log.info("MCP 资源读取: uri={}", request.getUri());
        McpResourceReadResponse response = resourceService.readResource(request.getUri());
        return ResponseEntity.ok(response);
    }

    // ==================== 健康检查 ====================

    /**
     * MCP 服务器健康检查
     */
    @GetMapping("/health")
    public ResponseEntity<HealthStatus> health() {
        return ResponseEntity.ok(HealthStatus.builder()
                .status("UP")
                .protocolVersion(PROTOCOL_VERSION)
                .serverName("ontomind-knowledge-base")
                .build());
    }

    // ==================== 内部类 ====================

    /**
     * 资源读取请求
     */
    @lombok.Data
    public static class ResourceReadRequest {
        private String uri;
    }

    /**
     * 健康状态
     */
    @lombok.Data
    @lombok.Builder
    public static class HealthStatus {
        private String status;
        private String protocolVersion;
        private String serverName;
    }
}
