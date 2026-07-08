import React, { useState, useMemo } from 'react';
import { Card, Tag, Collapse, Empty, Space, Badge, Tooltip, Segmented } from 'antd';
import {
  CheckCircleOutlined, CloseCircleOutlined, LoadingOutlined,
  RightOutlined, DownOutlined, ClockCircleOutlined,
  BulbOutlined, ToolOutlined, ThunderboltOutlined,
  RobotOutlined, ApiOutlined, CodeOutlined,
} from '@ant-design/icons';

interface TraceEvent {
  eventId: string;
  eventType: string;
  timestamp: string;
  parentId?: string;
  depth: number;
  name: string;
  status: 'pending' | 'running' | 'success' | 'failed';
  message?: string;
  data?: Record<string, any>;
  durationMs?: number;
  collapsible: boolean;
  category: string;
}

interface TracePanelProps {
  events: TraceEvent[];
  defaultCollapsed?: boolean;
  maxHeight?: number;
}

const CATEGORY_CONFIG: Record<string, { color: string; icon: React.ReactNode; label: string }> = {
  intent: { color: 'purple', icon: <BulbOutlined />, label: '意图识别' },
  plan: { color: 'blue', icon: <CodeOutlined />, label: '任务规划' },
  orchestrate: { color: 'cyan', icon: <ThunderboltOutlined />, label: '编排调度' },
  tool: { color: 'orange', icon: <ToolOutlined />, label: '工具调用' },
  skill: { color: 'green', icon: <ApiOutlined />, label: 'Skill调用' },
  mcp: { color: 'magenta', icon: <ApiOutlined />, label: 'MCP调用' },
  llm: { color: 'geekblue', icon: <RobotOutlined />, label: 'LLM调用' },
  general: { color: 'default', icon: <RightOutlined />, label: '通用' },
};

const STATUS_CONFIG: Record<string, { color: string; icon: React.ReactNode }> = {
  pending: { color: 'default', icon: <ClockCircleOutlined /> },
  running: { color: 'processing', icon: <LoadingOutlined spin /> },
  success: { color: 'success', icon: <CheckCircleOutlined /> },
  failed: { color: 'error', icon: <CloseCircleOutlined /> },
};

const TraceEventItem: React.FC<{ event: TraceEvent; allEvents: TraceEvent[] }> = ({ event, allEvents }) => {
  const [expanded, setExpanded] = useState(false);

  const children = useMemo(() =>
    allEvents.filter(e => e.parentId === event.eventId),
    [allEvents, event.eventId]
  );

  const categoryConfig = CATEGORY_CONFIG[event.category] || CATEGORY_CONFIG.general;
  const statusConfig = STATUS_CONFIG[event.status] || STATUS_CONFIG.pending;

  return (
    <div style={{ marginLeft: event.depth * 16 }}>
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          gap: 8,
          padding: '8px 12px',
          background: event.status === 'failed' ? '#fff2f0' : '#fafafa',
          borderRadius: 6,
          marginBottom: 4,
          cursor: event.collapsible ? 'pointer' : 'default',
        }}
        onClick={() => event.collapsible && setExpanded(!expanded)}
      >
        {/* 展开/折叠图标 */}
        {event.collapsible && (
          <span style={{ width: 16 }}>
            {expanded ? <DownOutlined /> : <RightOutlined />}
          </span>
        )}

        {/* 类别图标 */}
        <Tag color={categoryConfig.color} icon={categoryConfig.icon} style={{ margin: 0 }}>
          {categoryConfig.label}
        </Tag>

        {/* 事件名称 */}
        <span style={{ fontWeight: 500 }}>{event.name}</span>

        {/* 状态 */}
        <Tag color={statusConfig.color} icon={statusConfig.icon} style={{ margin: 0 }}>
          {event.status === 'running' ? '执行中' : event.status === 'success' ? '成功' : event.status === 'failed' ? '失败' : '等待'}
        </Tag>

        {/* 耗时 */}
        {event.durationMs !== undefined && (
          <span style={{ fontSize: 12, color: '#999' }}>
            {event.durationMs}ms
          </span>
        )}

        {/* 消息 */}
        {event.message && (
          <span style={{ fontSize: 12, color: '#666', flex: 1 }}>
            {event.message.slice(0, 100)}{event.message.length > 100 ? '...' : ''}
          </span>
        )}
      </div>

      {/* 展开内容 */}
      {expanded && (
        <div style={{ marginLeft: 24, marginTop: 4, marginBottom: 8 }}>
          {/* 详细数据 */}
          {event.data && Object.keys(event.data).length > 0 && (
            <div style={{ padding: 8, background: '#f5f5f5', borderRadius: 4, fontSize: 12 }}>
              <pre style={{ margin: 0, whiteSpace: 'pre-wrap', wordBreak: 'break-all' }}>
                {JSON.stringify(event.data, null, 2)}
              </pre>
            </div>
          )}

          {/* 子事件 */}
          {children.length > 0 && (
            <div style={{ marginTop: 8 }}>
              {children.map(child => (
                <TraceEventItem key={child.eventId} event={child} allEvents={allEvents} />
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
};

export const TracePanel: React.FC<TracePanelProps> = ({
  events,
  defaultCollapsed = true,
  maxHeight = 400,
}) => {
  const [filter, setFilter] = useState<string>('all');

  // 过滤事件
  const filteredEvents = useMemo(() => {
    if (filter === 'all') return events;
    return events.filter(e => e.category === filter);
  }, [events, filter]);

  // 获取顶层事件（没有parent或parent不在列表中）
  const rootEvents = useMemo(() =>
    filteredEvents.filter(e => !e.parentId || !filteredEvents.find(p => p.eventId === e.parentId)),
    [filteredEvents]
  );

  // 统计各类别数量
  const categoryCounts = useMemo(() => {
    const counts: Record<string, number> = {};
    events.forEach(e => {
      counts[e.category] = (counts[e.category] || 0) + 1;
    });
    return counts;
  }, [events]);

  if (events.length === 0) {
    return null;
  }

  return (
    <Card
      size="small"
      title={
        <Space>
          <span>执行轨迹</span>
          <Badge count={events.length} style={{ backgroundColor: '#722ed1' }} />
        </Space>
      }
      extra={
        <Space>
          <Segmented
            size="small"
            value={filter}
            onChange={(value) => setFilter(value as string)}
            options={[
              { value: 'all', label: '全部' },
              ...Object.entries(categoryCounts).map(([cat, count]) => ({
                value: cat,
                label: `${CATEGORY_CONFIG[cat]?.label || cat} (${count})`,
              })),
            ]}
          />
        </Space>
      }
      styles={{ body: { padding: 12, maxHeight, overflow: 'auto' } }}
    >
      {rootEvents.length > 0 ? (
        rootEvents.map(event => (
          <TraceEventItem key={event.eventId} event={event} allEvents={filteredEvents} />
        ))
      ) : (
        <Empty description="无匹配的事件" image={Empty.PRESENTED_IMAGE_SIMPLE} />
      )}
    </Card>
  );
};

export default TracePanel;
