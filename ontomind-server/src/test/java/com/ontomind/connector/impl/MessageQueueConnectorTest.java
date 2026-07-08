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

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

/**
 * MessageQueueConnector 单元测试
 */
@ExtendWith(MockitoExtension.class)
class MessageQueueConnectorTest {

    @Mock
    private ConnectorRegistry connectorRegistry;

    @Mock
    private ObjectMapper objectMapper;

    private MessageQueueConnector messageQueueConnector;

    private DataSource kafkaDataSource;
    private DataSource rabbitmqDataSource;
    private DataSource activemqDataSource;
    private DataSource invalidMqDataSource;

    @BeforeEach
    void setUp() {
        messageQueueConnector = new MessageQueueConnector(connectorRegistry, objectMapper);

        // 创建Kafka测试数据源
        kafkaDataSource = DataSource.builder()
                .id("kafka-ds-1")
                .tenantId("test-tenant")
                .name("Kafka Test")
                .type(DataSource.ConnectorType.mq)
                .configJson("{\"mqType\": \"kafka\", \"brokers\": \"localhost:9092\"}")
                .build();

        // 创建RabbitMQ测试数据源
        rabbitmqDataSource = DataSource.builder()
                .id("rabbitmq-ds-1")
                .tenantId("test-tenant")
                .name("RabbitMQ Test")
                .type(DataSource.ConnectorType.mq)
                .configJson("{\"mqType\": \"rabbitmq\", \"host\": \"localhost\", \"port\": 5672, \"virtualHost\": \"/\"}")
                .build();

        // 创建ActiveMQ测试数据源
        activemqDataSource = DataSource.builder()
                .id("activemq-ds-1")
                .tenantId("test-tenant")
                .name("ActiveMQ Test")
                .type(DataSource.ConnectorType.mq)
                .configJson("{\"mqType\": \"activemq\", \"url\": \"tcp://localhost:61616\"}")
                .build();

        // 创建无效消息队列类型数据源
        invalidMqDataSource = DataSource.builder()
                .id("invalid-ds-1")
                .tenantId("test-tenant")
                .name("Invalid MQ Test")
                .type(DataSource.ConnectorType.mq)
                .configJson("{\"mqType\": \"unknown\", \"brokers\": \"localhost:9092\"}")
                .build();
    }

    @Test
    void testTestConnection_KafkaSuccess() {
        // 模拟连接测试成功
        boolean result = messageQueueConnector.testConnection(kafkaDataSource);

        assertTrue(result);
    }

    @Test
    void testTestConnection_RabbitMQSuccess() {
        // 模拟连接测试成功
        boolean result = messageQueueConnector.testConnection(rabbitmqDataSource);

        assertTrue(result);
    }

    @Test
    void testTestConnection_ActiveMQSuccess() {
        // 模拟连接测试成功
        boolean result = messageQueueConnector.testConnection(activemqDataSource);

        assertTrue(result);
    }

    @Test
    void testTestConnection_InvalidMQType() {
        // 测试不支持的消息队列类型
        boolean result = messageQueueConnector.testConnection(invalidMqDataSource);

        assertFalse(result);
    }

    @Test
    void testTestConnection_Exception() {
        // 创建配置错误的数据源
        DataSource errorDataSource = DataSource.builder()
                .id("error-ds")
                .tenantId("test-tenant")
                .name("Error MQ")
                .type(DataSource.ConnectorType.mq)
                .configJson("invalid json") // 无效的JSON
                .build();

        boolean result = messageQueueConnector.testConnection(errorDataSource);

        assertFalse(result);
    }

    @Test
    void testDiscoverResources_Kafka() {
        // 测试发现Kafka主题和消费者组
        List<TableSchema> result = messageQueueConnector.discoverResources(kafkaDataSource);

        assertNotNull(result);
        assertEquals(2, result.size());

        // 验证包含Kafka主题表
        boolean hasTopicsTable = result.stream()
                .anyMatch(table -> "kafka_topics".equals(table.getTableName()));
        assertTrue(hasTopicsTable);

        // 验证包含消费者组表
        boolean hasConsumerGroupsTable = result.stream()
                .anyMatch(table -> "kafka_consumer_groups".equals(table.getTableName()));
        assertTrue(hasConsumerGroupsTable);
    }

    @Test
    void testDiscoverResources_RabbitMQ() {
        // 测试发现RabbitMQ队列和交换机
        List<TableSchema> result = messageQueueConnector.discoverResources(rabbitmqDataSource);

        assertNotNull(result);
        assertEquals(2, result.size());

        // 验证包含RabbitMQ队列表
        boolean hasQueuesTable = result.stream()
                .anyMatch(table -> "rabbitmq_queues".equals(table.getTableName()));
        assertTrue(hasQueuesTable);

        // 验证包含交换机表
        boolean hasExchangesTable = result.stream()
                .anyMatch(table -> "rabbitmq_exchanges".equals(table.getTableName()));
        assertTrue(hasExchangesTable);
    }

    @Test
    void testDiscoverResources_ActiveMQ() {
        // 测试发现ActiveMQ主题和队列
        List<TableSchema> result = messageQueueConnector.discoverResources(activemqDataSource);

        assertNotNull(result);
        assertEquals(2, result.size());

        // 验证包含ActiveMQ主题表
        boolean hasTopicsTable = result.stream()
                .anyMatch(table -> "activemq_topics".equals(table.getTableName()));
        assertTrue(hasTopicsTable);

        // 验证包含ActiveMQ队列表
        boolean hasQueuesTable = result.stream()
                .anyMatch(table -> "activemq_queues".equals(table.getTableName()));
        assertTrue(hasQueuesTable);
    }

    @Test
    void testDiscoverResources_InvalidMQType() {
        // 测试不支持的消息队列类型
        BusinessException exception = assertThrows(BusinessException.class, () -> {
            messageQueueConnector.discoverResources(invalidMqDataSource);
        });

        assertTrue(exception.getMessage().contains("不支持的消息队列类型"));
    }

    @Test
    void testDiscoverResources_Exception() {
        // 创建配置错误的数据源
        DataSource errorDataSource = DataSource.builder()
                .id("error-ds")
                .tenantId("test-tenant")
                .name("Error MQ")
                .type(DataSource.ConnectorType.mq)
                .configJson("invalid json") // 无效的JSON
                .build();

        BusinessException exception = assertThrows(BusinessException.class, () -> {
            messageQueueConnector.discoverResources(errorDataSource);
        });

        assertTrue(exception.getMessage().contains("发现消息队列资源失败"));
    }

    @Test
    void testGetName() {
        assertEquals("消息队列连接器", messageQueueConnector.getName());
    }

    @Test
    void testGetDescription() {
        assertNotNull(messageQueueConnector.getDescription());
        assertTrue(messageQueueConnector.getDescription().contains("Kafka"));
        assertTrue(messageQueueConnector.getDescription().contains("RabbitMQ"));
        assertTrue(messageQueueConnector.getDescription().contains("ActiveMQ"));
    }
}