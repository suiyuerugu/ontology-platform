import { useEffect, useState } from 'react';
import { Row, Col, Card, Statistic, Tooltip, Spin, Typography } from 'antd';
import {
  DatabaseOutlined,
  ApartmentOutlined,
  FileOutlined,
  CheckCircleOutlined,
  BulbOutlined,
  ApiOutlined,
  OrderedListOutlined,
} from '@ant-design/icons';
import client from '@/api/client';
import QuickStartGuide from './QuickStartGuide';

const { Title, Text } = Typography;

interface DashboardStats {
  datasourceCount: number;
  fileCount: number;
  swrlRuleCount: number;
  ontologyCount: number;
  totalClasses: number;
  totalProperties: number;
  instantiatedCount: number;
  skillCount: number;
  apiServiceCount: number;
}

const defaultStats: DashboardStats = {
  datasourceCount: 0,
  fileCount: 0,
  swrlRuleCount: 0,
  ontologyCount: 0,
  totalClasses: 0,
  totalProperties: 0,
  instantiatedCount: 0,
  skillCount: 0,
  apiServiceCount: 0,
};

const Dashboard: React.FC = () => {
  const [stats, setStats] = useState<DashboardStats>(defaultStats);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    loadData();
  }, []);

  const loadData = async () => {
    try {
      const safeGet = (url: string, params?: object) =>
        client.get(url, { params }).catch(() => ({ data: [] }));

      const [dsRes, ontRes, allFileRes, swrlRes, skillRes, apiRes, instantiationRes]: any[] =
        await Promise.all([
          safeGet('/datasources'),
          safeGet('/ontologies'),
          safeGet('/file-uploads/all-completed'),
          safeGet('/rules/swrl-count'),
          safeGet('/skills', { page: 0, size: 1 }),
          safeGet('/api-service-configs'),
          safeGet('/instantiation/tasks'),
        ]);

      const ontologies = ontRes.data || [];
      const totalClasses = ontologies.reduce((sum: number, o: any) => sum + (o.classCount || 0), 0);
      const totalProperties = ontologies.reduce((sum: number, o: any) => sum + (o.propertyCount || 0), 0);
      const instantiatedCount = instantiationRes.data?.length || 0;

      const skillCount = skillRes.data?.totalElements ?? (skillRes.data?.length || 0);

      // 处理分页和非分页响应
      const getCount = (res: any) => res.data?.totalElements ?? res.data?.content?.length ?? res.data?.length ?? 0;

      // 从数据库统计SWRL类型规则数量
      const swrlRuleCount = swrlRes.data ?? 0;

      setStats({
        datasourceCount: getCount(dsRes),
        fileCount: allFileRes.data?.length || 0,
        swrlRuleCount,
        ontologyCount: ontologies.length,
        totalClasses,
        totalProperties,
        instantiatedCount,
        skillCount,
        apiServiceCount: apiRes.data?.length || 0,
      });
    } catch {
      /* 静默处理 */
    } finally {
      setLoading(false);
    }
  };

  const statCardStyle = (borderColor: string): React.CSSProperties => ({
    borderLeft: `3px solid ${borderColor}`,
  });

  return (
    <Spin spinning={loading}>
      <div>
        <Title level={4}>资源概览</Title>

        {/* 数据层 - 3个卡片 */}
        <Row gutter={16} style={{ marginBottom: 16 }}>
          <Col span={8}>
            <Card className="dashboard-stat-card" style={statCardStyle('#1677ff')}>
              <Tooltip title="已连接的数据库、REST API等数据源">
                <Statistic title="数据源" value={stats.datasourceCount} prefix={<DatabaseOutlined style={{ color: '#1677ff' }} />} />
              </Tooltip>
            </Card>
          </Col>
          <Col span={8}>
            <Card className="dashboard-stat-card" style={statCardStyle('#52c41a')}>
              <Tooltip title="非结构化数据管理中的文件总数">
                <Statistic title="文件数" value={stats.fileCount} prefix={<FileOutlined style={{ color: '#52c41a' }} />} />
              </Tooltip>
            </Card>
          </Col>
          <Col span={8}>
            <Card className="dashboard-stat-card" style={statCardStyle('#722ed1')}>
              <Tooltip title="已创建的本体模型总数">
                <Statistic title="本体模型" value={stats.ontologyCount} prefix={<ApartmentOutlined style={{ color: '#722ed1' }} />} />
              </Tooltip>
            </Card>
          </Col>
        </Row>

        {/* 本体层 */}
        <Row gutter={16} style={{ marginBottom: 16 }}>
          <Col span={8}>
            <Card className="dashboard-stat-card" style={statCardStyle('#fa8c16')}>
              <Tooltip title="本体知识库管理中类型为SWRL的业务规则数量">
                <Statistic title="SWRL规则" value={stats.swrlRuleCount} prefix={<OrderedListOutlined style={{ color: '#fa8c16' }} />} />
              </Tooltip>
            </Card>
          </Col>
          <Col span={8}>
            <Card className="dashboard-stat-card" style={statCardStyle('#eb2f96')}>
              <Tooltip title="所有本体中的类和属性总数">
                <Statistic
                  title="类 / 属性"
                  value={`${stats.totalClasses} / ${stats.totalProperties}`}
                  prefix={<ApartmentOutlined style={{ color: '#eb2f96' }} />}
                />
              </Tooltip>
            </Card>
          </Col>
          <Col span={8}>
            <Card className="dashboard-stat-card" style={statCardStyle('#52c41a')}>
              <Tooltip title="本体实例化管理列表中的版本总数">
                <Statistic
                  title="本体实例化数量"
                  value={stats.instantiatedCount}
                  prefix={<CheckCircleOutlined style={{ color: '#52c41a' }} />}
                />
              </Tooltip>
            </Card>
          </Col>
        </Row>

        {/* 服务层 */}
        <Row gutter={16} style={{ marginBottom: 24 }}>
          <Col span={12}>
            <Card className="dashboard-stat-card" style={statCardStyle('#faad14')}>
              <Tooltip title="已配置的智能体技能">
                <Statistic title="技能数" value={stats.skillCount} prefix={<BulbOutlined style={{ color: '#faad14' }} />} />
              </Tooltip>
            </Card>
          </Col>
          <Col span={12}>
            <Card className="dashboard-stat-card" style={statCardStyle('#1677ff')}>
              <Tooltip title="已配置的本体API服务（SPARQL/REST/GraphQL）">
                <Statistic title="API服务" value={stats.apiServiceCount} prefix={<ApiOutlined style={{ color: '#1677ff' }} />} />
              </Tooltip>
            </Card>
          </Col>
        </Row>

        {/* 快速入门 */}
        <QuickStartGuide />
      </div>
    </Spin>
  );
};

export default Dashboard;
