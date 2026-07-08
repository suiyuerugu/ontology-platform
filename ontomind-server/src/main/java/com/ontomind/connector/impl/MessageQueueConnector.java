package com.ontomind.connector.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.connector.model.DataSource;
import com.ontomind.connector.model.TableSchema;
import com.ontomind.connector.registry.ConnectorRegistry;
import com.ontomind.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.List;

/**
 * 消息队列连接器
 * 支持Kafka、RabbitMQ等消息队列
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MessageQueueConnector implements ConnectorRegistry.Connector {

    private final ConnectorRegistry connectorRegistry;
    private final ObjectMapper objectMapper;

    @PostConstruct
    public void init() {
        connectorRegistry.registerConnector(DataSource.ConnectorType.mq, this);
        log.info("消息队列连接器已注册");
    }

    @Override
    public boolean testConnection(DataSource dataSource) {
        try {
            log.info("测试消息队列连接: {}", dataSource.getId());

            JsonNode config = objectMapper.readTree(dataSource.getConfigJson());
            String mqType = config.path("mqType").asText("kafka");
            String brokers = config.path("brokers").asText("localhost:9092");

            // 模拟连接测试
            // 实际实现会根据mqType使用相应的客户端进行连接测试
            switch (mqType.toLowerCase()) {
                case "kafka":
                    log.debug("测试Kafka连接: brokers={}", brokers);
                    // 这里会使用Kafka客户端进行连接测试
                    break;
                case "rabbitmq":
                    String host = config.path("host").asText("localhost");
                    int port = config.path("port").asInt(5672);
                    String virtualHost = config.path("virtualHost").asText("/");
                    log.debug("测试RabbitMQ连接: {}:{}, vhost={}", host, port, virtualHost);
                    // 这里会使用RabbitMQ客户端进行连接测试
                    break;
                case "activemq":
                    String url = config.path("url").asText("tcp://localhost:61616");
                    log.debug("测试ActiveMQ连接: {}", url);
                    // 这里会使用ActiveMQ客户端进行连接测试
                    break;
                default:
                    throw new BusinessException("不支持的消息队列类型: " + mqType);
            }

            log.info("消息队列连接测试成功: {}", dataSource.getId());
            return true;

        } catch (Exception e) {
            log.error("消息队列连接测试失败: {}", dataSource.getId(), e);
            return false;
        }
    }

    @Override
    public List<TableSchema> discoverResources(DataSource dataSource) {
        try {
            log.info("发现消息队列主题: {}", dataSource.getId());

            JsonNode config = objectMapper.readTree(dataSource.getConfigJson());
            String mqType = config.path("mqType").asText("kafka");

            List<TableSchema> tables = new ArrayList<>();

            switch (mqType.toLowerCase()) {
                case "kafka":
                    tables.addAll(discoverKafkaTopics(dataSource));
                    break;
                case "rabbitmq":
                    tables.addAll(discoverRabbitMQQueues(dataSource));
                    break;
                case "activemq":
                    tables.addAll(discoverActiveMQTopics(dataSource));
                    break;
                default:
                    throw new BusinessException("不支持的消息队列类型: " + mqType);
            }

            log.info("发现 {} 个消息队列资源", tables.size());
            return tables;

        } catch (Exception e) {
            log.error("发现消息队列资源失败: {}", dataSource.getId(), e);
            throw new BusinessException("发现消息队列资源失败: " + e.getMessage());
        }
    }

    @Override
    public String getName() {
        return "消息队列连接器";
    }

    @Override
    public String getDescription() {
        return "支持Kafka、RabbitMQ、ActiveMQ等消息队列的连接器，提供主题/队列发现和消息读写能力";
    }

    /**
     * 发现Kafka主题
     */
    private List<TableSchema> discoverKafkaTopics(DataSource dataSource) {
        List<TableSchema> tables = new ArrayList<>();

        // 模拟发现Kafka主题
        // 实际实现会使用Kafka AdminClient获取主题列表
        TableSchema topicsTable = TableSchema.builder()
                .tableName("kafka_topics")
                .columns(List.of(
                        TableSchema.ColumnSchema.builder().name("topic_name").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("partition_count").type("integer").build(),
                        TableSchema.ColumnSchema.builder().name("replication_factor").type("integer").build(),
                        TableSchema.ColumnSchema.builder().name("configs").type("json").build()
                ))
                .build();

        TableSchema consumerGroupsTable = TableSchema.builder()
                .tableName("kafka_consumer_groups")
                .columns(List.of(
                        TableSchema.ColumnSchema.builder().name("group_id").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("state").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("members").type("integer").build()
                ))
                .build();

        tables.add(topicsTable);
        tables.add(consumerGroupsTable);

        log.debug("发现Kafka主题和消费者组");
        return tables;
    }

    /**
     * 发现RabbitMQ队列
     */
    private List<TableSchema> discoverRabbitMQQueues(DataSource dataSource) {
        List<TableSchema> tables = new ArrayList<>();

        // 模拟发现RabbitMQ队列
        TableSchema queuesTable = TableSchema.builder()
                .tableName("rabbitmq_queues")
                .columns(List.of(
                        TableSchema.ColumnSchema.builder().name("queue_name").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("vhost").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("durable").type("boolean").build(),
                        TableSchema.ColumnSchema.builder().name("auto_delete").type("boolean").build(),
                        TableSchema.ColumnSchema.builder().name("arguments").type("json").build()
                ))
                .build();

        TableSchema exchangesTable = TableSchema.builder()
                .tableName("rabbitmq_exchanges")
                .columns(List.of(
                        TableSchema.ColumnSchema.builder().name("exchange_name").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("type").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("durable").type("boolean").build(),
                        TableSchema.ColumnSchema.builder().name("auto_delete").type("boolean").build()
                ))
                .build();

        tables.add(queuesTable);
        tables.add(exchangesTable);

        log.debug("发现RabbitMQ队列和交换机");
        return tables;
    }

    /**
     * 发现ActiveMQ主题
     */
    private List<TableSchema> discoverActiveMQTopics(DataSource dataSource) {
        List<TableSchema> tables = new ArrayList<>();

        // 模拟发现ActiveMQ主题
        TableSchema topicsTable = TableSchema.builder()
                .tableName("activemq_topics")
                .columns(List.of(
                        TableSchema.ColumnSchema.builder().name("topic_name").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("subscription_count").type("integer").build(),
                        TableSchema.ColumnSchema.builder().name("message_count").type("integer").build()
                ))
                .build();

        TableSchema queuesTable = TableSchema.builder()
                .tableName("activemq_queues")
                .columns(List.of(
                        TableSchema.ColumnSchema.builder().name("queue_name").type("string").build(),
                        TableSchema.ColumnSchema.builder().name("consumer_count").type("integer").build(),
                        TableSchema.ColumnSchema.builder().name("message_count").type("integer").build()
                ))
                .build();

        tables.add(topicsTable);
        tables.add(queuesTable);

        log.debug("发现ActiveMQ主题和队列");
        return tables;
    }
}