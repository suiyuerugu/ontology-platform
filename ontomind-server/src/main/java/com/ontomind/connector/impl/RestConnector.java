package com.ontomind.connector.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.connector.model.DataSource;
import com.ontomind.connector.model.TableSchema;
import com.ontomind.connector.registry.ConnectorRegistry;
import com.ontomind.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.List;

/**
 * REST API连接器
 * 支持OpenAPI/Swagger规范的API连接
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestConnector implements ConnectorRegistry.Connector {

    private final ConnectorRegistry connectorRegistry;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    @PostConstruct
    public void init() {
        connectorRegistry.registerConnector(DataSource.ConnectorType.rest, this);
        log.info("REST连接器已注册");
    }

    @Override
    public boolean testConnection(DataSource dataSource) {
        try {
            log.info("测试REST API连接: {}", dataSource.getId());

            JsonNode config = objectMapper.readTree(dataSource.getConfigJson());
            String baseUrl = config.path("baseUrl").asText();
            if (baseUrl.isEmpty()) {
                throw new BusinessException("REST配置缺少baseUrl");
            }

            // 发送健康检查请求
            String healthEndpoint = config.path("healthEndpoint").asText("/health");
            String url = baseUrl + healthEndpoint;

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            // 添加认证头（如果配置了）
            if (config.has("authType")) {
                String authType = config.path("authType").asText();
                if ("apiKey".equals(authType) && config.has("apiKey")) {
                    headers.set(config.path("apiKeyHeader").asText("X-API-Key"),
                            config.path("apiKey").asText());
                } else if ("bearer".equals(authType) && config.has("bearerToken")) {
                    headers.setBearerAuth(config.path("bearerToken").asText());
                }
            }

            HttpEntity<String> entity = new HttpEntity<>(headers);
            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.GET, entity, String.class);

            boolean success = response.getStatusCode().is2xxSuccessful();
            log.info("REST连接测试结果: {} - {}", dataSource.getId(), success);

            return success;

        } catch (Exception e) {
            log.error("REST连接测试失败: {}", dataSource.getId(), e);
            return false;
        }
    }

    @Override
    public List<TableSchema> discoverResources(DataSource dataSource) {
        try {
            log.info("发现REST API端点: {}", dataSource.getId());

            JsonNode config = objectMapper.readTree(dataSource.getConfigJson());
            String baseUrl = config.path("baseUrl").asText();
            String openApiUrl = config.path("openApiUrl").asText(baseUrl + "/openapi.json");
            String swaggerUrl = config.path("swaggerUrl").asText(baseUrl + "/swagger.json");

            List<TableSchema> tables = new ArrayList<>();

            // 尝试从OpenAPI/Swagger规范获取端点
            try {
                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_JSON);

                if (config.has("authType")) {
                    String authType = config.path("authType").asText();
                    if ("apiKey".equals(authType) && config.has("apiKey")) {
                        headers.set(config.path("apiKeyHeader").asText("X-API-Key"),
                                config.path("apiKey").asText());
                    } else if ("bearer".equals(authType) && config.has("bearerToken")) {
                        headers.setBearerAuth(config.path("bearerToken").asText());
                    }
                }

                HttpEntity<String> entity = new HttpEntity<>(headers);
                ResponseEntity<String> response = restTemplate.exchange(
                        openApiUrl, HttpMethod.GET, entity, String.class);

                if (response.getStatusCode().is2xxSuccessful()) {
                    tables.addAll(parseOpenApiSpec(response.getBody()));
                } else {
                    // 尝试Swagger
                    response = restTemplate.exchange(
                            swaggerUrl, HttpMethod.GET, entity, String.class);
                    if (response.getStatusCode().is2xxSuccessful()) {
                        tables.addAll(parseSwaggerSpec(response.getBody()));
                    }
                }
            } catch (Exception e) {
                log.warn("无法获取OpenAPI/Swagger规范，使用默认端点: {}", e.getMessage());
            }

            // 如果没有获取到规范，添加默认端点
            if (tables.isEmpty()) {
                tables.add(createDefaultEndpointTable());
            }

            log.info("发现 {} 个REST端点", tables.size());
            return tables;

        } catch (Exception e) {
            log.error("发现REST端点失败: {}", dataSource.getId(), e);
            throw new BusinessException("发现REST端点失败: " + e.getMessage());
        }
    }

    @Override
    public String getName() {
        return "REST API连接器";
    }

    @Override
    public String getDescription() {
        return "支持OpenAPI/Swagger规范的REST API连接器，提供端点发现和调用能力";
    }

    /**
     * 解析OpenAPI规范
     */
    private List<TableSchema> parseOpenApiSpec(String spec) {
        List<TableSchema> tables = new ArrayList<>();
        try {
            JsonNode root = objectMapper.readTree(spec);
            JsonNode paths = root.path("paths");

            TableSchema endpointsTable = TableSchema.builder()
                    .tableName("api_endpoints")
                    .columns(List.of(
                            TableSchema.ColumnSchema.builder().name("path").type("string").build(),
                            TableSchema.ColumnSchema.builder().name("method").type("string").build(),
                            TableSchema.ColumnSchema.builder().name("summary").type("string").build(),
                            TableSchema.ColumnSchema.builder().name("description").type("string").build(),
                            TableSchema.ColumnSchema.builder().name("operationId").type("string").build()
                    ))
                    .build();

            // 这里可以添加更复杂的解析逻辑
            tables.add(endpointsTable);
            log.debug("从OpenAPI规范解析端点");

        } catch (Exception e) {
            log.warn("OpenAPI规范解析失败", e);
        }
        return tables;
    }

    /**
     * 解析Swagger规范
     */
    private List<TableSchema> parseSwaggerSpec(String spec) {
        List<TableSchema> tables = new ArrayList<>();
        try {
            JsonNode root = objectMapper.readTree(spec);
            JsonNode paths = root.path("paths");

            TableSchema endpointsTable = TableSchema.builder()
                    .tableName("api_endpoints")
                    .columns(List.of(
                            TableSchema.ColumnSchema.builder().name("path").type("string").build(),
                            TableSchema.ColumnSchema.builder().name("method").type("string").build(),
                            TableSchema.ColumnSchema.builder().name("summary").type("string").build(),
                            TableSchema.ColumnSchema.builder().name("description").type("string").build(),
                            TableSchema.ColumnSchema.builder().name("operationId").type("string").build()
                    ))
                    .build();

            tables.add(endpointsTable);
            log.debug("从Swagger规范解析端点");

        } catch (Exception e) {
            log.warn("Swagger规范解析失败", e);
        }
        return tables;
    }

    /**
     * 创建默认端点表
     */
    private TableSchema createDefaultEndpointTable() {
        return TableSchema.builder()
                .tableName("api_endpoints")
                .columns(List.of(
                        TableSchema.ColumnSchema.builder().name("path").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("method").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("description").type("string").build()
                ))
                .build();
    }
}