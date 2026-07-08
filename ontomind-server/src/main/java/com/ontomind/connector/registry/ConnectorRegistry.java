package com.ontomind.connector.registry;

import com.ontomind.connector.model.DataSource;
import com.ontomind.connector.model.TableSchema;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 连接器注册表
 * 管理插件式连接器实现
 */
@Component
public class ConnectorRegistry {

    private final Map<DataSource.ConnectorType, Connector> connectors = new ConcurrentHashMap<>();

    /**
     * 注册连接器
     */
    public void registerConnector(DataSource.ConnectorType type, Connector connector) {
        connectors.put(type, connector);
    }

    /**
     * 获取连接器
     */
    public Connector getConnector(DataSource.ConnectorType type) {
        Connector connector = connectors.get(type);
        if (connector == null) {
            throw new IllegalArgumentException("未注册的连接器类型: " + type);
        }
        return connector;
    }

    /**
     * 测试连接
     */
    public boolean testConnection(DataSource dataSource) {
        Connector connector = getConnector(dataSource.getType());
        return connector.testConnection(dataSource);
    }

    /**
     * 发现表/端点/主题
     */
    public List<TableSchema> discoverResources(DataSource dataSource) {
        Connector connector = getConnector(dataSource.getType());
        return connector.discoverResources(dataSource);
    }

    /**
     * 获取连接器状态
     */
    public Map<DataSource.ConnectorType, Boolean> getConnectorStatus() {
        Map<DataSource.ConnectorType, Boolean> status = new ConcurrentHashMap<>();
        connectors.forEach((type, connector) -> {
            status.put(type, connector.isAvailable());
        });
        return status;
    }

    /**
     * 连接器接口
     */
    public interface Connector {
        /**
         * 测试连接
         */
        boolean testConnection(DataSource dataSource);

        /**
         * 发现资源（表、端点、主题等）
         */
        List<TableSchema> discoverResources(DataSource dataSource);

        /**
         * 连接器是否可用
         */
        default boolean isAvailable() {
            return true;
        }

        /**
         * 获取连接器名称
         */
        default String getName() {
            return this.getClass().getSimpleName();
        }

        /**
         * 获取连接器描述
         */
        default String getDescription() {
            return "";
        }
    }
}