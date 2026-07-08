import { useEffect, useState, useRef } from 'react';
import { Progress, Steps, Typography, Space, Tag, Timeline } from 'antd';
import {
  CheckCircleOutlined, LoadingOutlined, CloseCircleOutlined,
  ClockCircleOutlined, RobotOutlined,
} from '@ant-design/icons';
import { formatDuration } from '@/utils/format';
import type { BuildStep, AgentPhase } from '@/types';

const { Text } = Typography;

/** Agent 阶段配置 */
const phaseLabels: Record<AgentPhase, string> = {
  INIT: '初始化',
  PLAN: '规划',
  EXECUTE: '执行',
  VERIFY: '验证',
};

interface ProgressIndicatorProps {
  /** 当前阶段 */
  currentPhase: AgentPhase;
  /** 总进度 0-100 */
  progress: number;
  /** 构建步骤 */
  steps: BuildStep[];
  /** 状态 */
  status?: 'active' | 'success' | 'exception';
}

/**
 * 构建进度指示器组件
 * 展示 Agent 四阶段流程 + 步骤时间线 + 进度条
 */
export default function ProgressIndicator({
  currentPhase,
  progress,
  steps,
  status = 'active',
}: ProgressIndicatorProps) {
  const phaseIndex = ['INIT', 'PLAN', 'EXECUTE', 'VERIFY'].indexOf(currentPhase);

  /** 步骤状态图标 */
  const getStepIcon = (stepStatus: string) => {
    switch (stepStatus) {
      case 'COMPLETED': return <CheckCircleOutlined style={{ color: '#52c41a' }} />;
      case 'RUNNING': return <LoadingOutlined style={{ color: '#1677ff' }} />;
      case 'FAILED': return <CloseCircleOutlined style={{ color: '#ff4d4f' }} />;
      case 'SKIPPED': return <ClockCircleOutlined style={{ color: '#999' }} />;
      default: return <ClockCircleOutlined style={{ color: '#d9d9d9' }} />;
    }
  };

  return (
    <div>
      {/* Agent 阶段 Steps */}
      <Steps
        current={phaseIndex}
        status={status === 'exception' ? 'error' : status === 'success' ? 'finish' : 'process'}
        size="small"
        items={['INIT', 'PLAN', 'EXECUTE', 'VERIFY'].map((phase) => ({
          title: phaseLabels[phase as AgentPhase],
          icon: <RobotOutlined />,
        }))}
        style={{ marginBottom: 16 }}
      />

      {/* 总进度条 */}
      <div style={{ marginBottom: 16 }}>
        <Space>
          <Text type="secondary">总进度</Text>
          <Text strong>{progress}%</Text>
        </Space>
        <Progress
          percent={progress}
          status={status}
          strokeColor={{ '0%': '#1677ff', '50%': '#722ed1', '100%': '#52c41a' }}
          size="small"
        />
      </div>

      {/* 步骤时间线 */}
      {steps.length > 0 && (
        <Timeline
          items={steps.map((step) => ({
            color:
              step.status === 'COMPLETED' ? 'green' :
              step.status === 'RUNNING' ? 'blue' :
              step.status === 'FAILED' ? 'red' : 'gray',
            dot: getStepIcon(step.status),
            children: (
              <div>
                <Space>
                  <Text strong style={{ fontSize: 13 }}>{step.name}</Text>
                  <Tag>{phaseLabels[step.phase]}</Tag>
                  {step.duration != null && (
                    <Text type="secondary" style={{ fontSize: 12 }}>{formatDuration(step.duration)}</Text>
                  )}
                </Space>
                <div>
                  <Text type="secondary" style={{ fontSize: 12 }}>{step.description}</Text>
                </div>
                {step.output && (
                  <div style={{
                    marginTop: 4, padding: '4px 8px', background: '#f6ffed',
                    borderRadius: 4, border: '1px solid #b7eb8f',
                  }}>
                    <Text style={{ fontSize: 12 }}>{step.output}</Text>
                  </div>
                )}
                {step.error && (
                  <div style={{
                    marginTop: 4, padding: '4px 8px', background: '#fff2f0',
                    borderRadius: 4, border: '1px solid #ffccc7',
                  }}>
                    <Text type="danger" style={{ fontSize: 12 }}>{step.error}</Text>
                  </div>
                )}
              </div>
            ),
          }))}
        />
      )}
    </div>
  );
}
