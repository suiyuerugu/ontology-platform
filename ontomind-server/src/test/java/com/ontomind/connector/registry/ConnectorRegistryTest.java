package com.ontomind.connector.registry;

import com.ontomind.connector.model.DataSource;
import com.ontomind.connector.model.TableSchema;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * ConnectorRegistry 单元测试
 */
@ExtendWith(MockitoExtension.class)
class ConnectorRegistryTest {

    private ConnectorRegistry connectorRegistry;

    @Mock
    private ConnectorRegistry.Connector mockJdbcConnector;

    @Mock
    private ConnectorRegistry.Connector mockRestConnector;

    @Mock
    private ConnectorRegistry.Connector mockFileConnector;

    @Mock
    private ConnectorRegistry.Connector mockMqConnector;

    private DataSource jdbcDataSource;
    private DataSource restDataSource;
    private DataSource fileDataSource;
    private DataSource mqDataSource;

    @BeforeEach
    void setUp() {
        connectorRegistry = new ConnectorRegistry();

        // 创建测试数据源
        jdbcDataSource = DataSource.builder()
                .id("jdbc-ds-1")
                .tenantId("test-tenant")
                .name("JDBC DataSource")
                .type(DataSource.ConnectorType.jdbc)
                .configJson("{\"url\": \"jdbc:mysql://localhost:3306/test\"}")
                .build();

        restDataSource = DataSource.builder()
                .id("rest-ds-1")
                .tenantId("test-tenant")
                .name("REST API")
                .type(DataSource.ConnectorType.rest)
                .configJson("{\"baseUrl\": \"https://api.example.com\"}")
                .build();

        fileDataSource = DataSource.builder()
                .id("file-ds-1")
                .tenantId("test-tenant")
                .name("File Source")
                .type(DataSource.ConnectorType.file)
                .configJson("{\"path\": \"/data/files\"}")
                .build();

        mqDataSource = DataSource.builder()
                .id("mq-ds-1")
                .tenantId("test-tenant")
                .name("Message Queue")
                .type(DataSource.ConnectorType.mq)
                .configJson("{\"mqType\": \"kafka\", \"brokers\": \"localhost:9092\"}")
                .build();

        // 注册模拟连接器
        connectorRegistry.registerConnector(DataSource.ConnectorType.jdbc, mockJdbcConnector);
        connectorRegistry.registerConnector(DataSource.ConnectorType.rest, mockRestConnector);
        connectorRegistry.registerConnector(DataSource.ConnectorType.file, mockFileConnector);
        connectorRegistry.registerConnector(DataSource.ConnectorType.mq, mockMqConnector);
    }

    @Test
    void testRegisterAndGetConnector() {
        // 验证连接器已注册
        ConnectorRegistry.Connector jdbcConnector = connectorRegistry.getConnector(DataSource.ConnectorType.jdbc);
        assertSame(mockJdbcConnector, jdbcConnector);

        ConnectorRegistry.Connector restConnector = connectorRegistry.getConnector(DataSource.ConnectorType.rest);
        assertSame(mockRestConnector, restConnector);

        ConnectorRegistry.Connector fileConnector = connectorRegistry.getConnector(DataSource.ConnectorType.file);
        assertSame(mockFileConnector, fileConnector);

        ConnectorRegistry.Connector mqConnector = connectorRegistry.getConnector(DataSource.ConnectorType.mq);
        assertSame(mockMqConnector, mqConnector);
    }

    @Test
    void testGetConnector_NotRegistered() {
        // 测试获取未注册的连接器类型
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            // 假设有一个未注册的类型（实际上不存在）
            // 这里测试异常情况
            connectorRegistry.getConnector(DataSource.ConnectorType.valueOf("unknown"));
        });

        assertTrue(exception.getMessage().contains("未注册的连接器类型"));
    }

    @Test
    void testTestConnection_JDBC() {
        // 模拟JDBC连接测试成功
        when(mockJdbcConnector.testConnection(jdbcDataSource)).thenReturn(true);

        boolean result = connectorRegistry.testConnection(jdbcDataSource);

        assertTrue(result);
        verify(mockJdbcConnector, times(1)).testConnection(jdbcDataSource);
    }

    @Test
    void testTestConnection_REST() {
        // 模拟REST连接测试成功
        when(mockRestConnector.testConnection(restDataSource)).thenReturn(true);

        boolean result = connectorRegistry.testConnection(restDataSource);

        assertTrue(result);
        verify(mockRestConnector, times(1)).testConnection(restDataSource);
    }

    @Test
    void testTestConnection_File() {
        // 模拟文件连接器测试成功
        when(mockFileConnector.testConnection(fileDataSource)).thenReturn(true);

        boolean result = connectorRegistry.testConnection(fileDataSource);

        assertTrue(result);
        verify(mockFileConnector, times(1)).testConnection(fileDataSource);
    }

    @Test
    void testTestConnection_MQ() {
        // 模拟MQ连接测试成功
        when(mockMqConnector.testConnection(mqDataSource)).thenReturn(true);

        boolean result = connectorRegistry.testConnection(mqDataSource);

        assertTrue(result);
        verify(mockMqConnector, times(1)).testConnection(mqDataSource);
    }

    @Test
    void testTestConnection_Failure() {
        // 模拟连接测试失败
        when(mockJdbcConnector.testConnection(jdbcDataSource)).thenReturn(false);

        boolean result = connectorRegistry.testConnection(jdbcDataSource);

        assertFalse(result);
        verify(mockJdbcConnector, times(1)).testConnection(jdbcDataSource);
    }

    @Test
    void testDiscoverResources_JDBC() {
        // 模拟发现JDBC表
        TableSchema tableSchema = TableSchema.builder()
                .tableName("test_table")
                .build();
        List<TableSchema> tables = List.of(tableSchema);

        when(mockJdbcConnector.discoverResources(jdbcDataSource)).thenReturn(tables);

        List<TableSchema> result = connectorRegistry.discoverResources(jdbcDataSource);

        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals("test_table", result.get(0).getTableName());
        verify(mockJdbcConnector, times(1)).discoverResources(jdbcDataSource);
    }

    @Test
    void testDiscoverResources_REST() {
        // 模拟发现REST端点
        TableSchema endpointSchema = TableSchema.builder()
                .tableName("api_endpoints")
                .build();
        List<TableSchema> endpoints = List.of(endpointSchema);

        when(mockRestConnector.discoverResources(restDataSource)).thenReturn(endpoints);

        List<TableSchema> result = connectorRegistry.discoverResources(restDataSource);

        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals("api_endpoints", result.get(0).getTableName());
        verify(mockRestConnector, times(1)).discoverResources(restDataSource);
    }

    @Test
    void testDiscoverResources_MQ() {
        // 模拟发现MQ主题
        TableSchema topicSchema = TableSchema.builder()
                .tableName("mq_topics")
                .build();
        List<TableSchema> topics = List.of(topicSchema);

        when(mockMqConnector.discoverResources(mqDataSource)).thenReturn(topics);

        List<TableSchema> result = connectorRegistry.discoverResources(mqDataSource);

        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals("mq_topics", result.get(0).getTableName());
        verify(mockMqConnector, times(1)).discoverResources(mqDataSource);
    }

    @Test
    void testGetConnectorStatus() {
        // 设置连接器可用状态
        when(mockJdbcConnector.isAvailable()).thenReturn(true);
        when(mockRestConnector.isAvailable()).thenReturn(true);
        when(mockFileConnector.isAvailable()).thenReturn(false); // 文件连接器不可用
        when(mockMqConnector.isAvailable()).thenReturn(true);

        Map<DataSource.ConnectorType, Boolean> status = connectorRegistry.getConnectorStatus();

        assertNotNull(status);
        assertEquals(4, status.size());
        assertTrue(status.get(DataSource.ConnectorType.jdbc));
        assertTrue(status.get(DataSource.ConnectorType.rest));
        assertFalse(status.get(DataSource.ConnectorType.file));
        assertTrue(status.get(DataSource.ConnectorType.mq));
    }

    @Test
    void testConnectorInterfaceDefaults() {
        // 测试连接器接口的默认方法
        ConnectorRegistry.Connector connector = new ConnectorRegistry.Connector() {
            @Override
            public boolean testConnection(DataSource dataSource) {
                return true;
            }

            @Override
            public List<TableSchema> discoverResources(DataSource dataSource) {
                return List.of();
            }
        };

        // 验证默认方法
        assertTrue(connector.isAvailable());
        assertNotNull(connector.getName());
        assertNotNull(connector.getDescription());
    }
}