package com.ontomind.connector.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.connector.model.DataSource;
import com.ontomind.connector.model.TableSchema;
import com.ontomind.connector.registry.ConnectorRegistry;
import com.ontomind.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.*;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;

/**
 * RestConnector 单元测试
 */
@ExtendWith(MockitoExtension.class)
class RestConnectorTest {

    @Mock
    private ConnectorRegistry connectorRegistry;

    @Mock
    private RestTemplate restTemplate;

    private ObjectMapper objectMapper;
    private RestConnector restConnector;

    private DataSource restDataSource;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        restConnector = new RestConnector(connectorRegistry, restTemplate, objectMapper);

        // 创建测试数据源
        restDataSource = DataSource.builder()
                .id("rest-ds-1")
                .tenantId("test-tenant")
                .name("Test REST API")
                .type(DataSource.ConnectorType.rest)
                .configJson("{\"baseUrl\": \"https://api.example.com\", \"healthEndpoint\": \"/health\"}")
                .build();
    }

    @Test
    void testTestConnection_Success() {
        // 模拟REST响应
        ResponseEntity<String> responseEntity = new ResponseEntity<>("OK", HttpStatus.OK);
        Mockito.when(restTemplate.exchange(
                eq("https://api.example.com/health"),
                eq(HttpMethod.GET),
                any(HttpEntity.class),
                eq(String.class)))
                .thenReturn(responseEntity);

        boolean result = restConnector.testConnection(restDataSource);

        assertTrue(result);
    }

    @Test
    void testTestConnection_WithApiKeyAuth() {
        // 测试带API Key认证的连接
        DataSource apiKeyDataSource = DataSource.builder()
                .id("api-key-ds")
                .tenantId("test-tenant")
                .name("API Key REST")
                .type(DataSource.ConnectorType.rest)
                .configJson("{\"baseUrl\": \"https://api.example.com\", " +
                        "\"authType\": \"apiKey\", " +
                        "\"apiKey\": \"test-key-123\", " +
                        "\"apiKeyHeader\": \"X-API-Key\"}")
                .build();

        ResponseEntity<String> responseEntity = new ResponseEntity<>("OK", HttpStatus.OK);
        Mockito.when(restTemplate.exchange(
                eq("https://api.example.com/health"),
                eq(HttpMethod.GET),
                argThat((HttpEntity<?> entity) ->
                        entity.getHeaders().containsKey("X-API-Key") &&
                        entity.getHeaders().getFirst("X-API-Key").equals("test-key-123")),
                eq(String.class)))
                .thenReturn(responseEntity);

        boolean result = restConnector.testConnection(apiKeyDataSource);

        assertTrue(result);
    }

    @Test
    void testTestConnection_WithBearerTokenAuth() {
        // 测试带Bearer Token认证的连接
        DataSource bearerDataSource = DataSource.builder()
                .id("bearer-ds")
                .tenantId("test-tenant")
                .name("Bearer Token REST")
                .type(DataSource.ConnectorType.rest)
                .configJson("{\"baseUrl\": \"https://api.example.com\", " +
                        "\"authType\": \"bearer\", " +
                        "\"bearerToken\": \"eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9\"}")
                .build();

        ResponseEntity<String> responseEntity = new ResponseEntity<>("OK", HttpStatus.OK);
        Mockito.when(restTemplate.exchange(
                eq("https://api.example.com/health"),
                eq(HttpMethod.GET),
                argThat((HttpEntity<?> entity) ->
                        entity.getHeaders().containsKey(HttpHeaders.AUTHORIZATION) &&
                        entity.getHeaders().getFirst(HttpHeaders.AUTHORIZATION).startsWith("Bearer ")),
                eq(String.class)))
                .thenReturn(responseEntity);

        boolean result = restConnector.testConnection(bearerDataSource);

        assertTrue(result);
    }

    @Test
    void testTestConnection_Failure() {
        // 模拟连接失败
        Mockito.when(restTemplate.exchange(
                anyString(),
                eq(HttpMethod.GET),
                any(HttpEntity.class),
                eq(String.class)))
                .thenThrow(new RuntimeException("Connection refused"));

        boolean result = restConnector.testConnection(restDataSource);

        assertFalse(result);
    }

    @Test
    void testTestConnection_MissingBaseUrl() {
        // 测试缺少baseUrl配置
        DataSource invalidDataSource = DataSource.builder()
                .id("invalid-ds")
                .tenantId("test-tenant")
                .name("Invalid REST")
                .type(DataSource.ConnectorType.rest)
                .configJson("{\"healthEndpoint\": \"/health\"}") // 缺少baseUrl
                .build();

        // 这里应该抛出BusinessException，但testConnection方法会捕获异常并返回false
        boolean result = restConnector.testConnection(invalidDataSource);

        assertFalse(result);
    }

    @Test
    void testDiscoverResources_OpenApiSuccess() throws Exception {
        // 模拟OpenAPI规范响应
        String openApiSpec = """
                {
                    "openapi": "3.0.0",
                    "info": {"title": "Test API", "version": "1.0.0"},
                    "paths": {
                        "/users": {
                            "get": {"summary": "Get users", "operationId": "getUsers"}
                        }
                    }
                }
                """;

        ResponseEntity<String> responseEntity = new ResponseEntity<>(openApiSpec, HttpStatus.OK);
        Mockito.when(restTemplate.exchange(
                eq("https://api.example.com/openapi.json"),
                eq(HttpMethod.GET),
                any(HttpEntity.class),
                eq(String.class)))
                .thenReturn(responseEntity);

        List<TableSchema> result = restConnector.discoverResources(restDataSource);

        assertNotNull(result);
        assertFalse(result.isEmpty());
        assertEquals("api_endpoints", result.get(0).getTableName());
    }

    @Test
    void testDiscoverResources_SwaggerSuccess() throws Exception {
        // 模拟Swagger规范响应（OpenAPI失败后尝试Swagger）
        String swaggerSpec = """
                {
                    "swagger": "2.0",
                    "info": {"title": "Test API", "version": "1.0.0"},
                    "paths": {
                        "/products": {
                            "get": {"summary": "Get products", "operationId": "getProducts"}
                        }
                    }
                }
                """;

        // 第一次调用openapi.json失败
        Mockito.when(restTemplate.exchange(
                eq("https://api.example.com/openapi.json"),
                eq(HttpMethod.GET),
                any(HttpEntity.class),
                eq(String.class)))
                .thenThrow(new RuntimeException("Not found"));

        // 第二次调用swagger.json成功
        ResponseEntity<String> responseEntity = new ResponseEntity<>(swaggerSpec, HttpStatus.OK);
        Mockito.when(restTemplate.exchange(
                eq("https://api.example.com/swagger.json"),
                eq(HttpMethod.GET),
                any(HttpEntity.class),
                eq(String.class)))
                .thenReturn(responseEntity);

        List<TableSchema> result = restConnector.discoverResources(restDataSource);

        assertNotNull(result);
        assertFalse(result.isEmpty());
        assertEquals("api_endpoints", result.get(0).getTableName());
    }

    @Test
    void testDiscoverResources_FallbackToDefault() {
        // 模拟OpenAPI和Swagger都失败，回退到默认端点
        Mockito.when(restTemplate.exchange(
                anyString(),
                eq(HttpMethod.GET),
                any(HttpEntity.class),
                eq(String.class)))
                .thenThrow(new RuntimeException("API spec not available"));

        List<TableSchema> result = restConnector.discoverResources(restDataSource);

        assertNotNull(result);
        assertFalse(result.isEmpty());
        assertEquals("api_endpoints", result.get(0).getTableName());
    }

    @Test
    void testDiscoverResources_Exception() {
        // 模拟发现资源时发生异常
        DataSource invalidDataSource = DataSource.builder()
                .id("error-ds")
                .tenantId("test-tenant")
                .name("Error REST")
                .type(DataSource.ConnectorType.rest)
                .configJson("{\"baseUrl\": \"invalid-url\"}")
                .build();

        // 这里应该抛出BusinessException
        BusinessException exception = assertThrows(BusinessException.class, () -> {
            restConnector.discoverResources(invalidDataSource);
        });

        assertTrue(exception.getMessage().contains("发现REST端点失败"));
    }

    @Test
    void testGetName() {
        assertEquals("REST API连接器", restConnector.getName());
    }

    @Test
    void testGetDescription() {
        assertNotNull(restConnector.getDescription());
        assertTrue(restConnector.getDescription().contains("OpenAPI/Swagger"));
    }
}