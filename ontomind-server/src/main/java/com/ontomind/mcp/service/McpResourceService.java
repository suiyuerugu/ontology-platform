package com.ontomind.mcp.service;

import com.ontomind.mcp.model.*;
import com.ontomind.ontology.service.reasoning.ReasoningService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.jena.query.*;
import org.apache.jena.rdf.model.Model;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * MCP 资源服务 - 提供本体资源访问
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class McpResourceService {

    private final ReasoningService reasoningService;

    /**
     * 列出所有可用资源
     * 每个本体作为一个资源暴露
     */
    public List<McpResource> listResources() {
        List<McpResource> resources = new ArrayList<>();

        // 添加本体资源
        List<String> models = reasoningService.listLoadedModels();
        for (String modelId : models) {
            long tripleCount = reasoningService.getTripleCount(modelId);
            resources.add(McpResource.builder()
                    .uri("ontology://" + modelId)
                    .name("本体: " + modelId)
                    .description("本体知识库，包含 " + String.format("%,d", tripleCount) + " 个三元组")
                    .mimeType("application/rdf+xml")
                    .build());
        }

        // 添加 SPARQL 端点资源
        resources.add(McpResource.builder()
                .uri("sparql://endpoint")
                .name("SPARQL 查询端点")
                .description("执行 SPARQL 查询的端点")
                .mimeType("application/sparql-query")
                .build());

        return resources;
    }

    /**
     * 读取资源内容
     */
    public McpResourceReadResponse readResource(String uri) {
        log.info("读取资源: {}", uri);

        try {
            if (uri.startsWith("ontology://")) {
                return readOntologyResource(uri.substring("ontology://".length()));
            } else if (uri.equals("sparql://endpoint")) {
                return readSparqlEndpointResource();
            } else {
                return McpResourceReadResponse.builder()
                        .contents(List.of(McpContent.text("未知资源类型: " + uri)))
                        .build();
            }
        } catch (Exception e) {
            log.error("读取资源失败: {}", e.getMessage(), e);
            return McpResourceReadResponse.builder()
                    .contents(List.of(McpContent.text("读取资源失败: " + e.getMessage())))
                    .build();
        }
    }

    /**
     * 读取本体资源（导出为 Turtle 格式）
     */
    private McpResourceReadResponse readOntologyResource(String ontologyId) {
        Model model = reasoningService.getLoadedModel(ontologyId);
        if (model == null) {
            return McpResourceReadResponse.builder()
                    .contents(List.of(McpContent.text("本体未加载: " + ontologyId)))
                    .build();
        }

        try {
            // 导出为 Turtle 格式
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            model.write(baos, "TURTLE");
            String turtleContent = baos.toString("UTF-8");

            return McpResourceReadResponse.builder()
                    .contents(List.of(McpContent.text(turtleContent)))
                    .mimeType("text/turtle")
                    .build();
        } catch (Exception e) {
            log.error("导出本体失败", e);
            return McpResourceReadResponse.builder()
                    .contents(List.of(McpContent.text("导出失败: " + e.getMessage())))
                    .build();
        }
    }

    /**
     * 读取 SPARQL 端点资源说明
     */
    private McpResourceReadResponse readSparqlEndpointResource() {
        StringBuilder sb = new StringBuilder();
        sb.append("# SPARQL 查询端点\n\n");
        sb.append("## 使用方法\n\n");
        sb.append("使用 `sparql_query` 工具执行 SPARQL 查询。\n\n");
        sb.append("## 示例查询\n\n");
        sb.append("```sparql\n");
        sb.append("# 查询所有类\n");
        sb.append("PREFIX owl: <http://www.w3.org/2002/07/owl#>\n");
        sb.append("PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\n");
        sb.append("SELECT ?class ?label WHERE {\n");
        sb.append("  ?class a owl:Class .\n");
        sb.append("  OPTIONAL { ?class rdfs:label ?label }\n");
        sb.append("}\n");
        sb.append("```\n");

        return McpResourceReadResponse.builder()
                .contents(List.of(McpContent.text(sb.toString())))
                .mimeType("text/markdown")
                .build();
    }
}
