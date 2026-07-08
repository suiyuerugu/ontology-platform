import { useNavigate } from 'react-router-dom';
import { Card, Button, Typography } from 'antd';
import {
  DatabaseOutlined,
  ApartmentOutlined,
  ThunderboltOutlined,
  BulbOutlined,
  ArrowRightOutlined,
  PlusOutlined,
  CloudUploadOutlined,
  RobotOutlined,
  ImportOutlined,
  RocketOutlined,
  SearchOutlined,
  CommentOutlined,
  ApiOutlined,
  FileSearchOutlined,
  PartitionOutlined,
  RightOutlined,
} from '@ant-design/icons';

const { Text, Title } = Typography;

interface StepAction {
  label: string;
  icon: React.ReactNode;
  path: string;
  primary?: boolean;
}

interface StepConfig {
  number: number;
  title: string;
  subtitle: string;
  icon: React.ReactNode;
  color: string;
  gradient: string;
  description: string;
  highlight: string;
  actions: StepAction[];
}

const steps: StepConfig[] = [
  {
    number: 1,
    title: '数据集成',
    subtitle: '第一步',
    icon: <DatabaseOutlined />,
    color: '#1677ff',
    gradient: 'linear-gradient(135deg, #1677ff 0%, #4096ff 100%)',
    description: '连接数据源、上传文档，将数据统一接入平台',
    highlight: '接入数据，夯实基础',
    actions: [
      { label: '添加数据源', icon: <PlusOutlined />, path: '/datasource', primary: true },
      { label: '上传文件', icon: <CloudUploadOutlined />, path: '/unstructured-data' },
    ],
  },
  {
    number: 2,
    title: '本体自动提取',
    subtitle: '第二步',
    icon: <ApartmentOutlined />,
    color: '#722ed1',
    gradient: 'linear-gradient(135deg, #722ed1 0%, #9254de 100%)',
    description: 'AI智能分析文档，自动提取本体模型结构',
    highlight: '智能提取，构建模型',
    actions: [
      { label: 'AI 智能提取', icon: <RobotOutlined />, path: '/unstructured-data', primary: true },
      { label: '生成TTL文件', icon: <ImportOutlined />, path: '/ontology' },
    ],
  },
  {
    number: 3,
    title: '本体实例化',
    subtitle: '第三步',
    icon: <ThunderboltOutlined />,
    color: '#13c2c2',
    gradient: 'linear-gradient(135deg, #13c2c2 0%, #36cfc9 100%)',
    description: '数据映射到本体结构，生成知识图谱实例数据',
    highlight: '映射实例，形成图谱',
    actions: [
      { label: '新建实例化', icon: <RocketOutlined />, path: '/instantiation', primary: true },
      { label: '本体知识浏览', icon: <SearchOutlined />, path: '/instantiation/data-browser' },
    ],
  },
  {
    number: 4,
    title: '本体智能应用',
    subtitle: '第四步',
    icon: <BulbOutlined />,
    color: '#fa8c16',
    gradient: 'linear-gradient(135deg, #fa8c16 0%, #ffc069 100%)',
    description: '知识问答、API服务、智能体，释放知识价值',
    highlight: '智能应用，见效赋能',
    actions: [
      { label: '知识问答', icon: <CommentOutlined />, path: '/ontology-app/knowledge-service', primary: true },
      { label: 'API服务', icon: <ApiOutlined />, path: '/ontology-app/api-service' },
      { label: '智能体', icon: <BulbOutlined />, path: '/ontology-agent' },
    ],
  },
];

// 底部流程节点配置
const flowNodes = [
  { key: 'data', label: '原始数据', desc: '结构化数据、非结构化数据', icon: <DatabaseOutlined />, color: '#1677ff' },
  { key: 'process', label: '智能处理', desc: 'AI提取、映射生成', icon: <RobotOutlined />, color: '#722ed1' },
  { key: 'ontology', label: '本体知识图谱', desc: '对象类、属性、关系、业务规则', icon: <PartitionOutlined />, color: '#13c2c2' },
  { key: 'value', label: '业务价值', desc: '问答、API、智能体', icon: <BulbOutlined />, color: '#fa8c16' },
];

const QuickStartGuide: React.FC = () => {
  const navigate = useNavigate();

  return (
    <>
      {/* 标题与页面"资源概览"对齐 */}
      <Title level={4} style={{ marginBottom: 16 }}>
        快速入门
      </Title>

      <Card
        className="quick-start-guide-card"
        styles={{
          body: { padding: 0 },
        }}
      >
        {/* Header */}
        <div className="quick-start-header">
          <div className="header-content">
            <Title level={4} style={{ margin: 0, color: '#fff' }}>
              三步配置，一步应用
            </Title>
            <Text style={{ color: 'rgba(255,255,255,0.85)', fontSize: 14 }}>
              快速发挥平台价值，从数据集成到智能应用
            </Text>
          </div>
          <div className="header-flow">
            <span className="flow-item">数据集成</span>
            <RightOutlined className="flow-arrow" />
            <span className="flow-item">本体自动提取</span>
            <RightOutlined className="flow-arrow" />
            <span className="flow-item">本体实例化</span>
            <RightOutlined className="flow-arrow" />
            <span className="flow-item highlight">智能应用</span>
          </div>
        </div>

        {/* Steps - 横向排列 */}
        <div
          style={{
            display: 'flex',
            flexDirection: 'row',
            flexWrap: 'nowrap',
            padding: '24px 16px',
            gap: 0,
            background: '#fafafa',
          }}
        >
          {steps.map((step, idx) => (
            <div
              key={step.number}
              style={{
                display: 'flex',
                flexDirection: 'row',
                alignItems: 'center',
                flex: 1,
                minWidth: 0,
              }}
            >
              <div
                className="step-card"
                style={{
                  '--step-color': step.color,
                  '--step-gradient': step.gradient,
                  flex: 1,
                  minWidth: 0,
                  display: 'flex',
                  flexDirection: 'column',
                  alignItems: 'center',
                  textAlign: 'center',
                  background: '#fff',
                  borderRadius: 12,
                  padding: 20,
                  position: 'relative',
                  border: '1px solid #e8e8e8',
                  minHeight: 200,
                } as React.CSSProperties}
              >
                <div className="step-content" style={{ width: '100%' }}>
                  {/* 标题一行显示：第一步：数据集成 */}
                  <div
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      gap: 6,
                      fontSize: 15,
                      fontWeight: 600,
                      marginBottom: 8,
                      flexWrap: 'nowrap',
                      whiteSpace: 'nowrap',
                    }}
                  >
                    <span style={{ color: step.color }}>{step.subtitle}：</span>
                    <span>{step.icon}</span>
                    <span>{step.title}</span>
                  </div>
                  <div
                    className="step-highlight"
                    style={{ color: step.color, marginBottom: 8 }}
                  >
                    {step.highlight}
                  </div>
                  <div className="step-description">{step.description}</div>
                </div>
                <div
                  className="step-actions"
                  style={{
                    display: 'flex',
                    flexWrap: 'nowrap',
                    justifyContent: 'center',
                    gap: 8,
                    marginTop: 12,
                  }}
                >
                  {step.actions.map((action) => (
                    <Button
                      key={action.label}
                      type={action.primary ? 'primary' : 'default'}
                      size="small"
                      icon={action.icon}
                      onClick={() => navigate(action.path)}
                      style={
                        action.primary
                          ? { background: step.color, borderColor: step.color }
                          : {}
                      }
                    >
                      {action.label}
                    </Button>
                  ))}
                </div>
              </div>
              {idx < steps.length - 1 && (
                <div
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    width: 40,
                    fontSize: 18,
                    color: '#d9d9d9',
                    flexShrink: 0,
                  }}
                >
                  <ArrowRightOutlined style={{ color: step.color }} />
                </div>
              )}
            </div>
          ))}
        </div>

        {/* Bottom Flow Diagram - 卡片样式横向排列 */}
        <div className="quick-start-flow-diagram">
          <div className="flow-title">
            <FileSearchOutlined /> 从数据到本体的价值转化流程
          </div>
          <div
            style={{
              display: 'flex',
              flexDirection: 'row',
              alignItems: 'center',
              justifyContent: 'center',
              flexWrap: 'nowrap',
              gap: 0,
            }}
          >
            {flowNodes.map((node, idx) => (
              <div
                key={node.key}
                style={{
                  display: 'flex',
                  flexDirection: 'row',
                  alignItems: 'center',
                  flex: 1,
                  minWidth: 0,
                }}
              >
                <div
                  className="flow-node-card"
                  style={{
                    flex: 1,
                    minWidth: 0,
                    display: 'flex',
                    flexDirection: 'column',
                    alignItems: 'center',
                    textAlign: 'center',
                    background: '#fff',
                    borderRadius: 12,
                    padding: '16px 12px',
                    border: `1px solid ${node.color}33`,
                    boxShadow: '0 2px 8px rgba(0,0,0,0.06)',
                    transition: 'all 0.3s ease',
                  }}
                >
                  <div
                    style={{
                      width: 40,
                      height: 40,
                      borderRadius: 10,
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      fontSize: 20,
                      color: '#fff',
                      marginBottom: 8,
                      background: `linear-gradient(135deg, ${node.color} 0%, ${node.color}cc 100%)`,
                    }}
                  >
                    {node.icon}
                  </div>
                  <div style={{ fontSize: 14, fontWeight: 600, color: '#1f1f1f', marginBottom: 4 }}>
                    {node.label}
                  </div>
                  <div style={{ fontSize: 12, color: '#8c8c8c' }}>{node.desc}</div>
                </div>
                {idx < flowNodes.length - 1 && (
                  <div
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      width: 40,
                      flexShrink: 0,
                    }}
                  >
                    <ArrowRightOutlined style={{ color: '#d9d9d9', fontSize: 16 }} />
                  </div>
                )}
              </div>
            ))}
          </div>
        </div>
      </Card>
    </>
  );
};

export default QuickStartGuide;
