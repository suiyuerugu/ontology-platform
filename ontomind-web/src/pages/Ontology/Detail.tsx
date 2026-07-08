import { useEffect, useState, useRef, useCallback } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import {
  Card, Tabs, Table, Button, Space, Typography, Tag, message,
  Modal, Form, Input, Select, Popconfirm, Empty, Badge, Alert, Paragraph, Dropdown,
} from 'antd';
import {
  ArrowLeftOutlined, PlusOutlined, DeleteOutlined,
  ApartmentOutlined, LinkOutlined, ExportOutlined,
  CheckCircleOutlined, WarningOutlined, CloseCircleOutlined,
  RobotOutlined, AimOutlined,
} from '@ant-design/icons';
import type { ColumnsType } from 'antd/es/table';
import {
  getOntology, getObjectTypes, getLinkTypes,
  createObjectType, createLinkType,
  deleteObjectType, deleteLinkType,
  updateLinkType, updateObjectPosition,
  exportOntology, validateOntology,
} from '@/api/ontology';
import { formatDateTime } from '@/utils/format';
import type { Ontology, ObjectType, LinkType, CreateObjectTypeRequest, CreateLinkTypeRequest, ValidationReport } from '@/types';

const { Title, Text } = Typography;

/**
 * 本体详情页
 * 包含对象类型列表、链接类型列表、图谱可视化、验证报告四个 Tab
 */
export default function OntologyDetail() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const [ontology, setOntology] = useState<Ontology | null>(null);
  const [objectTypes, setObjectTypes] = useState<ObjectType[]>([]);
  const [linkTypes, setLinkTypes] = useState<LinkType[]>([]);
  const [loading, setLoading] = useState(true);
  const [activeTab, setActiveTab] = useState('objects');

  // 创建对象类型 Modal
  const [objModalOpen, setObjModalOpen] = useState(false);
  const [objForm] = Form.useForm();
  const [objSubmitting, setObjSubmitting] = useState(false);

  // 创建链接类型 Modal
  const [linkModalOpen, setLinkModalOpen] = useState(false);
  const [linkForm] = Form.useForm();
  const [linkSubmitting, setLinkSubmitting] = useState(false);

  // 验证报告
  const [validationReport, setValidationReport] = useState<ValidationReport | null>(null);
  const [validating, setValidating] = useState(false);

  // 图谱可视化 ref
  const graphRef = useRef<HTMLDivElement>(null);
  const graphInstRef = useRef<any>(null);

  // 节点位置（用 ref 保存，避免位置更新触发 renderGraph 重建）
  const nodePositionsRef = useRef<Record<string, { x: number; y: number }>>({});

  // 右键菜单状态
  const [contextMenuVisible, setContextMenuVisible] = useState(false);
  const [contextMenuPosition, setContextMenuPosition] = useState({ x: 0, y: 0 });
  const [contextMenuNode, setContextMenuNode] = useState<ObjectType | null>(null);
  const [isDrawingEdge, setIsDrawingEdge] = useState(false);

  // 创建关系 Modal
  const [createEdgeModalVisible, setCreateEdgeModalVisible] = useState(false);
  const [edgeDraft, setEdgeDraft] = useState<{ sourceId: string; targetId: string } | null>(null);
  const [createEdgeForm] = Form.useForm();
  const [createEdgeSubmitting, setCreateEdgeSubmitting] = useState(false);

  // 编辑关系 Modal
  const [editEdgeModalVisible, setEditEdgeModalVisible] = useState(false);
  const [selectedEdge, setSelectedEdge] = useState<LinkType | null>(null);
  const [editEdgeForm] = Form.useForm();
  const [editEdgeSubmitting, setEditEdgeSubmitting] = useState(false);

  useEffect(() => {
    if (id) {
      loadOntology();
      loadObjectTypes();
      loadLinkTypes();
    }
  }, [id]);

  /** 加载本体详情 */
  const loadOntology = async () => {
    setLoading(true);
    try {
      const data = await getOntology(id!);
      setOntology(data);
    } catch {
      setOntology({
        id: 'o1', name: '银行信贷风控本体', iriPrefix: 'http://ontomind.org/credit/',
        description: '银行信贷风控领域本体模型，包含客户、贷款、抵押物等核心概念',
        industryTemplate: 'FIBO', status: 'PUBLISHED', version: 3,
        objectTypes: [], linkTypes: [],
        createdAt: '2026-03-28T10:00:00Z', updatedAt: '2026-03-30T15:00:00Z', createdBy: 'admin',
      });
    } finally {
      setLoading(false);
    }
  };

  /** 加载对象类型 */
  const loadObjectTypes = async () => {
    try {
      const data = await getObjectTypes(id!);
      setObjectTypes(data);
    } catch {
      setObjectTypes([
        { id: 'ot1', ontologyId: 'o1', iri: 'http://ontomind.org/credit/Customer', label: 'Customer', description: '客户', createdAt: '2026-03-28T10:00:00Z', properties: [
          { id: 'p1', iri: 'customerId', label: '客户ID', dataType: 'string', required: true, multivalued: false },
          { id: 'p2', iri: 'fullName', label: '姓名', dataType: 'string', required: true, multivalued: false },
          { id: 'p3', iri: 'idNumber', label: '身份证号', dataType: 'string', required: true, multivalued: false },
        ] },
        { id: 'ot2', ontologyId: 'o1', iri: 'http://ontomind.org/credit/Loan', label: 'Loan', description: '贷款', createdAt: '2026-03-28T10:00:00Z', properties: [
          { id: 'p4', iri: 'loanId', label: '贷款ID', dataType: 'string', required: true, multivalued: false },
          { id: 'p5', iri: 'amount', label: '贷款金额', dataType: 'decimal', required: true, multivalued: false },
          { id: 'p6', iri: 'term', label: '贷款期限', dataType: 'integer', required: true, multivalued: false },
        ] },
        { id: 'ot3', ontologyId: 'o1', iri: 'http://ontomind.org/credit/Collateral', label: 'Collateral', description: '抵押物', createdAt: '2026-03-28T10:00:00Z', properties: [] },
        { id: 'ot4', ontologyId: 'o1', iri: 'http://ontomind.org/credit/RiskAssessment', label: 'RiskAssessment', description: '风险评估', createdAt: '2026-03-28T10:00:00Z', properties: [] },
        { id: 'ot5', ontologyId: 'o1', iri: 'http://ontomind.org/credit/Repayment', label: 'Repayment', description: '还款记录', parentIri: 'http://ontomind.org/credit/Loan', createdAt: '2026-03-28T10:00:00Z', properties: [] },
      ]);
    }
  };

  /** 加载链接类型 */
  const loadLinkTypes = async () => {
    try {
      const data = await getLinkTypes(id!);
      setLinkTypes(data);
    } catch {
      setLinkTypes([
        { id: 'lt1', ontologyId: 'o1', iri: 'http://ontomind.org/credit/hasLoan', label: 'hasLoan', description: '客户拥有贷款', domain: 'Customer', range: 'Loan', createdAt: '2026-03-28T10:00:00Z', properties: [] },
        { id: 'lt2', ontologyId: 'o1', iri: 'http://ontomind.org/credit/hasCollateral', label: 'hasCollateral', description: '贷款关联抵押物', domain: 'Loan', range: 'Collateral', createdAt: '2026-03-28T10:00:00Z', properties: [] },
        { id: 'lt3', ontologyId: 'o1', iri: 'http://ontomind.org/credit/assessedBy', label: 'assessedBy', description: '风险评估', domain: 'Loan', range: 'RiskAssessment', createdAt: '2026-03-28T10:00:00Z', properties: [] },
      ]);
    }
  };

  /** 创建对象类型 */
  const handleCreateObjectType = async () => {
    try {
      const values = await objForm.validateFields();
      setObjSubmitting(true);
      const data: CreateObjectTypeRequest = {
        ontologyId: id!,
        iri: values.iri,
        label: values.label,
        description: values.description,
        parentIri: values.parentIri,
      };
      await createObjectType(data);
      message.success('对象类型创建成功');
      setObjModalOpen(false);
      objForm.resetFields();
      loadObjectTypes();
    } catch {
      // 校验或 API 错误
    } finally {
      setObjSubmitting(false);
    }
  };

  /** 创建链接类型 */
  const handleCreateLinkType = async () => {
    try {
      const values = await linkForm.validateFields();
      setLinkSubmitting(true);
      const data: CreateLinkTypeRequest = {
        ontologyId: id!,
        iri: values.iri,
        label: values.label,
        description: values.description,
        domain: values.domain,
        range: values.range,
      };
      await createLinkType(data);
      message.success('链接类型创建成功');
      setLinkModalOpen(false);
      linkForm.resetFields();
      loadLinkTypes();
    } catch {
      // 校验或 API 错误
    } finally {
      setLinkSubmitting(false);
    }
  };

  /** 验证本体 */
  const handleValidate = async () => {
    setValidating(true);
    try {
      const report = await validateOntology(id!);
      setValidationReport(report);
    } catch {
      setValidationReport({
        ontologyId: id!,
        status: 'WARNING',
        errors: [],
        warnings: [
          { type: 'WARNING', message: 'RiskAssessment 类缺少必要属性', element: 'RiskAssessment', rule: 'RDF-REQUIRED-PROPS' },
          { type: 'WARNING', message: 'hasCollateral 属性缺少定义域约束', element: 'hasCollateral', rule: 'OWL-DOMAIN' },
        ],
        validatedAt: new Date().toISOString(),
      });
    } finally {
      setValidating(false);
    }
  };

  /** 导出本体 */
  const handleExport = async () => {
    try {
      const blob = await exportOntology(id!, 'TURTLE');
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `${ontology?.name || 'ontology'}.ttl`;
      a.click();
      URL.revokeObjectURL(url);
      message.success('导出成功');
    } catch {
      message.error('导出失败');
    }
  };

  /** 对象类型表格列 */
  const objColumns: ColumnsType<ObjectType> = [
    {
      title: '标签',
      dataIndex: 'label',
      key: 'label',
      render: (label: string) => (
        <Space>
          <ApartmentOutlined style={{ color: '#722ed1' }} />
          <Text strong>{label}</Text>
        </Space>
      ),
    },
    {
      title: 'IRI',
      dataIndex: 'iri',
      key: 'iri',
      ellipsis: true,
      render: (iri: string) => <Text code style={{ fontSize: 12 }}>{iri}</Text>,
    },
    { title: '描述', dataIndex: 'description', key: 'description', width: 120, ellipsis: true },
    { title: '属性数', key: 'propCount', width: 80, align: 'center', render: (_: unknown, record) => record.properties?.length || 0 },
    {
      title: '操作', key: 'actions', width: 60,
      render: (_: unknown, record) => (
        <Popconfirm title="确定删除？" onConfirm={async () => { await deleteObjectType(id!, record.id); loadObjectTypes(); }} okText="确定" cancelText="取消">
          <Button type="link" size="small" danger icon={<DeleteOutlined />} />
        </Popconfirm>
      ),
    },
  ];

  /** 链接类型表格列 */
  const linkColumns: ColumnsType<LinkType> = [
    {
      title: '标签', dataIndex: 'label', key: 'label',
      render: (label: string) => (<Space><LinkOutlined style={{ color: '#1677ff' }} /><Text strong>{label}</Text></Space>),
    },
    {
      title: 'IRI', dataIndex: 'iri', key: 'iri', ellipsis: true,
      render: (iri: string) => <Text code style={{ fontSize: 12 }}>{iri}</Text>,
    },
    { title: '定义域', dataIndex: 'domain', key: 'domain', width: 120, render: (v: string) => <Tag color="blue">{v}</Tag> },
    { title: '值域', dataIndex: 'range', key: 'range', width: 120, render: (v: string) => <Tag color="green">{v}</Tag> },
    { title: '描述', dataIndex: 'description', key: 'description', ellipsis: true },
    {
      title: '操作', key: 'actions', width: 60,
      render: (_: unknown, record) => (
        <Popconfirm title="确定删除？" onConfirm={async () => { await deleteLinkType(id!, record.id); loadLinkTypes(); }} okText="确定" cancelText="取消">
          <Button type="link" size="small" danger icon={<DeleteOutlined />} />
        </Popconfirm>
      ),
    },
  ];

  /** 渲染图谱可视化 */
  const renderGraph = useCallback(async () => {
    if (!graphRef.current) return;
    if (objectTypes.length === 0 && linkTypes.length === 0) return;

    try {
      const { Graph: G6Graph } = await import('@antv/g6');

      // 销毁旧实例
      if (graphInstRef.current) {
        graphInstRef.current.destroy();
        graphInstRef.current = null;
      }

      const NODE_COLORS = [
        '#1677ff', '#722ed1', '#13c2c2', '#eb2f96', '#fa8c16',
        '#52c41a', '#2f54eb', '#f5222d', '#faad14', '#a0d911',
      ];

      // 构建颜色映射
      const classColorMap: Record<string, string> = {};
      objectTypes.forEach((cls: ObjectType, i: number) => {
        classColorMap[cls.iri || cls.id] = NODE_COLORS[i % NODE_COLORS.length];
      });

      // 构建节点
      const nodes = objectTypes.map((cls: ObjectType, i: number) => {
        const label = cls.label || cls.iri?.split('/').pop() || `Class${i}`;
        const color = NODE_COLORS[i % NODE_COLORS.length];
        const savedPos = nodePositionsRef.current[cls.iri || cls.id];
        const hasPos = savedPos && typeof savedPos.x === 'number' && typeof savedPos.y === 'number';

        return {
          id: cls.iri || cls.id,
          label,
          data: { ...cls, color },
          x: savedPos?.x,
          y: savedPos?.y,
          // 固定已有位置的节点，防止布局引擎重新计算
          fx: hasPos ? savedPos.x : undefined,
          fy: hasPos ? savedPos.y : undefined,
          style: {
            fill: '#fff',
            stroke: color,
            lineWidth: 1.5,
            shadowColor: 'rgba(0,0,0,0.08)',
            shadowBlur: 6,
            labelText: label,
            labelFill: '#1a1a1a',
            labelFontSize: 12,
            labelFontWeight: 500,
            size: 40,
          },
          type: 'circle',
        };
      });

      // 构建边
      const edges: any[] = [];
      linkTypes.forEach((link: LinkType, i: number) => {
        const sourceNode = objectTypes.find(
          (o) => o.label === link.sourceType || o.iri === link.sourceType
        );
        const targetNode = objectTypes.find(
          (o) => o.label === link.targetType || o.iri === link.targetType
        );
        if (!sourceNode || !targetNode) return;

        const edgeColor = classColorMap[sourceNode.iri || sourceNode.id] || '#666';
        edges.push({
          id: `edge-${link.id || i}`,
          source: sourceNode.iri || sourceNode.id,
          target: targetNode.iri || targetNode.id,
          label: link.label,
          data: link,
          style: {
            stroke: edgeColor,
            lineWidth: 1.5,
            opacity: 0.7,
            endArrow: true,
            endArrowFill: edgeColor,
            endArrowSize: 6,
            labelText: link.label,
            labelFill: '#555',
            labelFontSize: 10,
            labelAutoRotate: true,
            labelBackground: true,
            labelBackgroundFill: '#fff',
            labelBackgroundOpacity: 0.95,
            labelPadding: [2, 6, 2, 6],
            labelBackgroundRadius: 3,
          },
        });
      });

      // 继承边（虚线）
      objectTypes.forEach((cls: ObjectType, i: number) => {
        if (cls.parentIri) {
          const parentNode = objectTypes.find(
            (o) => o.iri === cls.parentIri || o.label === cls.parentIri
          );
          if (parentNode) {
            edges.push({
              id: `inherit-${i}`,
              source: cls.iri || cls.id,
              target: parentNode.iri || parentNode.id,
              data: { isInherit: true },
              style: {
                stroke: '#888',
                lineWidth: 1.2,
                lineDash: [6, 4],
                opacity: 0.6,
                endArrow: true,
                endArrowSize: 10,
                endArrowFill: '#fff',
                endArrowStroke: '#888',
              },
            });
          }
        }
      });

      // 布局配置 - 居上显示
      const hasInheritance = objectTypes.some((o) => o.parentIri);
      const containerWidth = graphRef.current?.clientWidth || 800;
      const layoutConfig = hasInheritance
        ? { type: 'dagre', rankdir: 'TB', nodesep: 40, ranksep: 80, preventOverlap: true, align: 'UL' }
        : { type: 'force', preventOverlap: true, nodeSpacing: 50, linkDistance: 150, center: [containerWidth / 2, 150] };

      const graph = new G6Graph({
        container: graphRef.current,
        autoFit: 'view',
        data: { nodes, edges },
        layout: layoutConfig,
        node: {
          style: { labelText: (d: any) => d.label || '' },
          state: {
            selected: { lineWidth: 3, shadowBlur: 12, shadowColor: 'rgba(22,119,255,0.4)' },
            hover: { lineWidth: 3, shadowBlur: 12, shadowColor: 'rgba(22,119,255,0.3)' },
          },
        },
        edge: {
          style: { endArrow: true },
          state: { selected: { lineWidth: 3, stroke: '#1677ff' } },
        },
        behaviors: [
          'drag-canvas',
          'zoom-canvas',
          'drag-element',
          'click-select',
          {
            type: 'create-edge',
            trigger: 'drag',
            shouldBegin: (e: any) => isDrawingEdge && e.targetType === 'node',
            shouldEnd: (e: any) => e.targetType === 'node',
          },
        ],
        plugins: [{
          type: 'tooltip',
          getContent: (e: any) => {
            const model = e.target?.getModel?.();
            if (!model?.data) return '';
            const d = model.data;
            const items = [`<b>${d.label}</b>`];
            if (d.iri) items.push(`<span style="color:#999">${d.iri}</span>`);
            if (d.description) items.push(d.description);
            if (d.sourceType && d.targetType) items.push(`<span style="color:#888">${d.sourceType} → ${d.targetType}</span>`);
            return `<div style="padding:8px 12px;font-size:12px;line-height:1.8">${items.join('<br/>')}</div>`;
          },
        }],
      });

      graph.render();
      // fitView 后调整到顶部显示
      try {
        graph.fitView(40);
        // 获取画布尺寸，将视图移到顶部
        const canvasSize = graph.getSize();
        if (canvasSize) {
          const graphData = graph.getData();
          const nodes = graphData?.nodes || [];
          if (nodes.length > 0) {
            const minY = Math.min(...nodes.map((n: any) => n.y ?? 0));
            // 调整画布位置，使最小 y 值靠近顶部 padding
            const offsetY = 60 - minY;
            graph.panBy([0, offsetY > 0 ? offsetY : 0]);
          }
        }
      } catch { /* ignore */ }

      // 事件监听
      // 节点右键菜单
      graph.on('node:contextmenu', (evt: any) => {
        evt.preventDefault?.() || evt.e?.preventDefault?.();
        const model = evt.target?.getModel?.();
        if (model) {
          const nodeData = objectTypes.find(o => o.iri === model.id || o.id === model.id);
          setContextMenuNode(nodeData || null);
          setContextMenuPosition({ x: evt.e?.clientX || evt.clientX || 0, y: evt.e?.clientY || evt.clientY || 0 });
          setContextMenuVisible(true);
        }
      });

      // 点击画布关闭右键菜单
      graph.on('canvas:click', () => {
        setContextMenuVisible(false);
        if (isDrawingEdge) {
          setIsDrawingEdge(false);
        }
      });

      // 节点拖拽结束 - 保存位置
      graph.on('node:dragend', async (evt: any) => {
        const model = evt.target?.getModel?.();
        if (model && id) {
          // 通过 graph API 获取最新节点位置
          const nodeData = graph.getNodeData(model.id);
          const position = { x: nodeData?.x ?? model.x ?? 0, y: nodeData?.y ?? model.y ?? 0 };

          // 节点 id 是 IRI，需要找到数据库 UUID 来调用 API
          const nodeObjType = objectTypes.find(ot => ot.iri === model.id || ot.id === model.id);
          const dbId = nodeObjType?.id; // 数据库 UUID

          try {
            // 只有用数据库 UUID 才能正确保存到后端
            if (dbId) {
              await updateObjectPosition(id, dbId, position);
            }
            // 更新本地位置缓存（键用 IRI，与节点 id 一致）
            nodePositionsRef.current[model.id] = position;
            // 同步更新 objectTypes 状态中的 positionJson
            setObjectTypes(prev => prev.map(ot => {
              if (ot.iri === model.id || ot.id === model.id) {
                return { ...ot, positionJson: JSON.stringify(position) };
              }
              return ot;
            }));
            // 固定节点在新位置，防止布局引擎重新计算
            graph.updateNodeData([{
              id: model.id,
              x: position.x,
              y: position.y,
              fx: position.x,
              fy: position.y,
            }]);
          } catch (e) {
            console.error('保存位置失败', e);
          }
        }
      });

      // 边创建 - 打开创建对话框
      graph.on('edge:create', (evt: any) => {
        const { source, target } = evt;
        setEdgeDraft({ sourceId: source.id, targetId: target.id });
        setCreateEdgeModalVisible(true);
        setIsDrawingEdge(false);
        // 自动生成默认值
        const sourceNode = objectTypes.find(o => o.iri === source.id);
        const targetNode = objectTypes.find(o => o.iri === target.id);
        const cleanLabel = (label: string) => label.replace(/[^a-zA-Z0-9]/g, '');
        const sourceLabel = sourceNode?.label || '';
        const targetLabel = targetNode?.label || '';
        const autoLabel = `has${targetLabel}`;
        const autoIri = `${ontology?.iriPrefix || 'http://ontomind.org/ontology/'}${cleanLabel(sourceLabel)}To${cleanLabel(targetLabel)}`;
        const autoDescription = `${sourceLabel} 到 ${targetLabel} 的关系`;
        createEdgeForm.setFieldsValue({
          label: autoLabel,
          iri: autoIri,
          description: autoDescription,
        });
      });

      // 边双击 - 打开编辑对话框
      graph.on('edge:dblclick', (evt: any) => {
        const model = evt.target?.getModel?.();
        if (model?.data && !model.data.isInherit) {
          setSelectedEdge(model.data);
          editEdgeForm.setFieldsValue({
            label: model.data.label,
            iri: model.data.iri,
            description: model.data.description,
          });
          setEditEdgeModalVisible(true);
        }
      });

      graphInstRef.current = graph;
    } catch (e) {
      console.error('G6 渲染失败:', e);
    }
  }, [objectTypes, linkTypes, id, ontology, isDrawingEdge, createEdgeForm, editEdgeForm]);

  // 自动渲染图谱
  useEffect(() => {
    if (activeTab === 'graph') {
      // 从 objectType 的 positionJson 加载位置到 ref
      const positions: Record<string, { x: number; y: number }> = {};
      objectTypes.forEach((ot: ObjectType) => {
        if (ot.positionJson) {
          try {
            const pos = JSON.parse(ot.positionJson);
            positions[ot.iri || ot.id] = pos;
          } catch {}
        }
      });
      nodePositionsRef.current = positions;
      renderGraph();
    }
    return () => {
      if (graphInstRef.current) {
        graphInstRef.current.destroy();
        graphInstRef.current = null;
      }
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeTab, objectTypes, linkTypes]);

  /** 创建关系 */
  const handleCreateEdge = async () => {
    try {
      const values = await createEdgeForm.validateFields();
      setCreateEdgeSubmitting(true);
      const sourceNode = objectTypes.find(o => o.iri === edgeDraft?.sourceId);
      const targetNode = objectTypes.find(o => o.iri === edgeDraft?.targetId);

      await createLinkType(id!, {
        iri: values.iri,
        label: values.label,
        sourceType: sourceNode?.label || edgeDraft?.sourceId || '',
        targetType: targetNode?.label || edgeDraft?.targetId || '',
        description: values.description,
      });

      message.success('关系创建成功');
      setCreateEdgeModalVisible(false);
      createEdgeForm.resetFields();
      loadLinkTypes();
    } catch (e) {
      message.error('创建失败');
    } finally {
      setCreateEdgeSubmitting(false);
    }
  };

  /** 编辑关系 */
  const handleEditEdge = async () => {
    try {
      const values = await editEdgeForm.validateFields();
      setEditEdgeSubmitting(true);

      await updateLinkType(id!, selectedEdge!.id, {
        label: values.label,
        iri: values.iri,
        description: values.description,
      });

      message.success('关系已更新');
      setEditEdgeModalVisible(false);
      loadLinkTypes();
    } catch (e) {
      message.error('更新失败');
    } finally {
      setEditEdgeSubmitting(false);
    }
  };

  /** 自动布局优化 - 16:9 比例，居上显示 */
  const handleAutoLayout = async () => {
    if (!graphInstRef.current || objectTypes.length === 0) return;

    const graph = graphInstRef.current;
    const containerWidth = graphRef.current?.clientWidth || 800;
    const containerHeight = 500;

    // 计算16:9的最佳尺寸，确保不超过容器
    const aspectRatio = 16 / 9;
    let layoutWidth = containerWidth;
    let layoutHeight = containerHeight;

    if (layoutWidth / layoutHeight > aspectRatio) {
      layoutWidth = layoutHeight * aspectRatio;
    } else {
      layoutHeight = layoutWidth / aspectRatio;
    }

    // 计算网格布局
    const nodeCount = objectTypes.length;
    const cols = Math.ceil(Math.sqrt(nodeCount * aspectRatio));
    const rows = Math.ceil(nodeCount / cols);

    const padding = 60;
    const nodeSpacingX = (layoutWidth - padding * 2) / Math.max(cols - 1, 1);
    const nodeSpacingY = (layoutHeight - padding * 2) / Math.max(rows - 1, 1);

    // 居上偏移（水平居中，垂直靠上）
    const offsetX = (containerWidth - layoutWidth) / 2 + padding;
    const offsetY = padding; // 从顶部开始，而不是居中

    // 计算每个节点的新位置
    const updates: any[] = [];
    const newPositions: Record<string, { x: number; y: number }> = {};

    objectTypes.forEach((ot, i) => {
      const col = i % cols;
      const row = Math.floor(i / cols);
      const x = offsetX + col * nodeSpacingX;
      const y = offsetY + row * nodeSpacingY;
      const nodeId = ot.iri || ot.id;

      newPositions[nodeId] = { x, y };
      updates.push({
        id: nodeId,
        x,
        y,
        fx: x,
        fy: y,
      });
    });

    // 更新图形
    graph.updateNodeData(updates);

    // 保存所有节点位置到后端（使用数据库 UUID）
    try {
      await Promise.all(
        objectTypes.map((ot) => {
          const nodeId = ot.iri || ot.id;
          const pos = newPositions[nodeId];
          if (pos && ot.id) {
            return updateObjectPosition(id!, ot.id, pos); // 用数据库 UUID
          }
          return Promise.resolve();
        })
      );

      // 更新本地缓存和状态
      nodePositionsRef.current = newPositions;
      setObjectTypes(prev => prev.map(ot => {
        const nodeId = ot.iri || ot.id;
        if (newPositions[nodeId]) {
          return { ...ot, positionJson: JSON.stringify(newPositions[nodeId]) };
        }
        return ot;
      }));

      message.success('布局优化完成');
    } catch (e) {
      console.error('保存布局失败', e);
      message.error('布局保存失败');
    }
  };

  /** 渲染图谱容器 */
  const renderGraphContainer = () => {
    if (objectTypes.length === 0 && linkTypes.length === 0) {
      return <Empty description="暂无本体数据，请先添加对象类型和链接类型" />;
    }
    return (
      <div>
        <div style={{ marginBottom: 12, textAlign: 'right' }}>
          <Button icon={<AimOutlined />} onClick={handleAutoLayout}>
            自动布局
          </Button>
        </div>
        <div
          ref={graphRef}
          onContextMenu={(e) => e.preventDefault()}
          style={{
            width: '100%',
            height: 500,
            border: '1px solid #f0f0f0',
            borderRadius: 8,
            background: '#fafafa',
            cursor: isDrawingEdge ? 'crosshair' : 'default',
          }}
        />
      </div>
    );
  };

  /** 渲染验证报告 */
  const renderValidation = () => (
    <div>
      <div style={{ marginBottom: 16, textAlign: 'right' }}>
        <Button type="primary" icon={<RobotOutlined />} loading={validating} onClick={handleValidate}>
          运行验证
        </Button>
      </div>
      {validationReport ? (
        <div>
          <Alert
            message={validationReport.status === 'VALID' ? '验证通过' : validationReport.status === 'WARNING' ? '存在警告' : '存在错误'}
            description={`共 ${validationReport.errors.length} 个错误，${validationReport.warnings.length} 个警告`}
            type={validationReport.status === 'VALID' ? 'success' : validationReport.status === 'WARNING' ? 'warning' : 'error'}
            showIcon style={{ marginBottom: 16 }}
          />
          {validationReport.errors.length > 0 && (
            <Card title={<Space><CloseCircleOutlined style={{ color: '#ff4d4f' }} /><span>错误 ({validationReport.errors.length})</span></Space>} size="small" style={{ marginBottom: 16 }}>
              {validationReport.errors.map((err, i) => (
                <div key={i} style={{ padding: '8px 0', borderBottom: '1px solid #f0f0f0' }}>
                  <Text type="danger">{err.message}</Text><br />
                  <Text type="secondary" style={{ fontSize: 12 }}>元素: {err.element} | 规则: {err.rule}</Text>
                </div>
              ))}
            </Card>
          )}
          {validationReport.warnings.length > 0 && (
            <Card title={<Space><WarningOutlined style={{ color: '#faad14' }} /><span>警告 ({validationReport.warnings.length})</span></Space>} size="small">
              {validationReport.warnings.map((warn, i) => (
                <div key={i} style={{ padding: '8px 0', borderBottom: '1px solid #f0f0f0' }}>
                  <Text type="warning">{warn.message}</Text><br />
                  <Text type="secondary" style={{ fontSize: 12 }}>元素: {warn.element} | 规则: {warn.rule}</Text>
                </div>
              ))}
            </Card>
          )}
        </div>
      ) : (
        <Empty description={'点击"运行验证"按钮检查本体的合规性'} />
      )}
    </div>
  );

  if (loading) return <Card loading />;

  return (
    <div>
      {/* 顶部导航 */}
      <div style={{ display: 'flex', alignItems: 'center', marginBottom: 16 }}>
        <Button type="text" icon={<ArrowLeftOutlined />} onClick={() => navigate('/ontology')} style={{ marginRight: 8 }} />
        <div style={{ flex: 1 }}>
          <Title level={4} style={{ margin: 0 }}>{ontology?.name || '本体详情'}</Title>
          <Text type="secondary">{ontology?.iriPrefix}</Text>
        </div>
        <Space>
          <Tag color={ontology?.status === 'PUBLISHED' ? 'success' : 'default'}>
            {ontology?.status === 'PUBLISHED' ? '已发布' : '草稿'}
          </Tag>
          <Tag>v{ontology?.version || 0}</Tag>
          <Button icon={<ExportOutlined />} onClick={handleExport}>导出</Button>
        </Space>
      </div>

      {ontology?.description && <Paragraph type="secondary" style={{ marginBottom: 16 }}>{ontology.description}</Paragraph>}

      {/* Tabs */}
      <Card>
        <Tabs
          activeKey={activeTab}
          onChange={setActiveTab}
          items={[
            {
              key: 'objects',
              label: <Space><ApartmentOutlined /><span>对象类型</span><Badge count={objectTypes.length} showZero style={{ backgroundColor: '#722ed1' }} /></Space>,
              children: (
                <div>
                  <div style={{ marginBottom: 12, textAlign: 'right' }}>
                    <Button type="primary" size="small" icon={<PlusOutlined />} onClick={() => setObjModalOpen(true)}>添加对象类型</Button>
                  </div>
                  <Table columns={objColumns} dataSource={objectTypes} rowKey="id" pagination={false} size="small" />
                </div>
              ),
            },
            {
              key: 'links',
              label: <Space><LinkOutlined /><span>链接类型</span><Badge count={linkTypes.length} showZero style={{ backgroundColor: '#1677ff' }} /></Space>,
              children: (
                <div>
                  <div style={{ marginBottom: 12, textAlign: 'right' }}>
                    <Button type="primary" size="small" icon={<PlusOutlined />} onClick={() => setLinkModalOpen(true)}>添加链接类型</Button>
                  </div>
                  <Table columns={linkColumns} dataSource={linkTypes} rowKey="id" pagination={false} size="small" />
                </div>
              ),
            },
            {
              key: 'graph',
              label: <Space><ApartmentOutlined /><span>图谱可视化</span></Space>,
              children: renderGraphContainer(),
            },
            {
              key: 'validation',
              label: <Space><CheckCircleOutlined /><span>验证报告</span></Space>,
              children: renderValidation(),
            },
          ]}
        />
      </Card>

      {/* 创建对象类型 Modal */}
      <Modal title="添加对象类型" open={objModalOpen} onOk={handleCreateObjectType} onCancel={() => setObjModalOpen(false)} confirmLoading={objSubmitting} okText="创建" cancelText="取消">
        <Form form={objForm} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item label="IRI" name="iri" rules={[{ required: true, message: '请输入 IRI' }]}>
            <Input placeholder="如：http://ontomind.org/credit/Person" />
          </Form.Item>
          <Form.Item label="标签" name="label" rules={[{ required: true, message: '请输入标签' }]}>
            <Input placeholder="如：Person" />
          </Form.Item>
          <Form.Item label="父类 IRI" name="parentIri">
            <Select placeholder="选择父类（可选）" allowClear options={objectTypes.map((ot) => ({ label: ot.label, value: ot.iri }))} />
          </Form.Item>
          <Form.Item label="描述" name="description">
            <Input.TextArea placeholder="对象类型描述（可选）" rows={2} />
          </Form.Item>
        </Form>
      </Modal>

      {/* 创建链接类型 Modal */}
      <Modal title="添加链接类型" open={linkModalOpen} onOk={handleCreateLinkType} onCancel={() => setLinkModalOpen(false)} confirmLoading={linkSubmitting} okText="创建" cancelText="取消">
        <Form form={linkForm} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item label="IRI" name="iri" rules={[{ required: true, message: '请输入 IRI' }]}>
            <Input placeholder="如：http://ontomind.org/credit/hasAccount" />
          </Form.Item>
          <Form.Item label="标签" name="label" rules={[{ required: true, message: '请输入标签' }]}>
            <Input placeholder="如：hasAccount" />
          </Form.Item>
          <Form.Item label="定义域" name="domain" rules={[{ required: true, message: '请选择定义域' }]}>
            <Select placeholder="选择定义域类" options={objectTypes.map((ot) => ({ label: ot.label, value: ot.label }))} />
          </Form.Item>
          <Form.Item label="值域" name="range" rules={[{ required: true, message: '请选择值域' }]}>
            <Select placeholder="选择值域类" options={objectTypes.map((ot) => ({ label: ot.label, value: ot.label }))} />
          </Form.Item>
          <Form.Item label="描述" name="description">
            <Input.TextArea placeholder="链接类型描述（可选）" rows={2} />
          </Form.Item>
        </Form>
      </Modal>

      {/* 创建关系 Modal */}
      <Modal
        title="创建关系"
        open={createEdgeModalVisible}
        onOk={handleCreateEdge}
        onCancel={() => {
          setCreateEdgeModalVisible(false);
          createEdgeForm.resetFields();
        }}
        confirmLoading={createEdgeSubmitting}
        okText="创建"
        cancelText="取消"
      >
        <Form form={createEdgeForm} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item label="关系名称" name="label" rules={[{ required: true, message: '请输入关系名称' }]}>
            <Input placeholder="如：hasAccount" />
          </Form.Item>
          <Form.Item label="IRI" name="iri" rules={[{ required: true, message: '请输入 IRI' }]}>
            <Input placeholder="自动生成，可修改" />
          </Form.Item>
          <Form.Item label="描述" name="description">
            <Input.TextArea placeholder="关系描述（可选）" rows={2} />
          </Form.Item>
          {edgeDraft && (
            <Alert
              type="info"
              message={`从 ${objectTypes.find(o => o.iri === edgeDraft.sourceId)?.label || edgeDraft.sourceId} 到 ${objectTypes.find(o => o.iri === edgeDraft.targetId)?.label || edgeDraft.targetId}`}
              style={{ marginBottom: 16 }}
            />
          )}
        </Form>
      </Modal>

      {/* 编辑关系 Modal */}
      <Modal
        title="编辑关系"
        open={editEdgeModalVisible}
        onOk={handleEditEdge}
        onCancel={() => setEditEdgeModalVisible(false)}
        confirmLoading={editEdgeSubmitting}
        okText="保存"
        cancelText="取消"
      >
        <Form form={editEdgeForm} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item label="关系名称" name="label" rules={[{ required: true, message: '请输入关系名称' }]}>
            <Input />
          </Form.Item>
          <Form.Item label="IRI" name="iri" rules={[{ required: true, message: '请输入 IRI' }]}>
            <Input />
          </Form.Item>
          <Form.Item label="描述" name="description">
            <Input.TextArea rows={2} />
          </Form.Item>
        </Form>
      </Modal>

      {/* 右键菜单 - 添加关系 */}
      {contextMenuVisible && contextMenuNode && (
        <Dropdown
          open={contextMenuVisible}
          onOpenChange={(visible) => {
            if (!visible) setContextMenuVisible(false);
          }}
          menu={{
            items: [
              {
                key: 'addRelation',
                icon: <PlusOutlined />,
                label: '+关系',
              },
            ],
            onClick: ({ key }) => {
              if (key === 'addRelation') {
                setIsDrawingEdge(true);
                setContextMenuVisible(false);
                message.info(`请从「${contextMenuNode.label}」拖拽连线到目标对象`);
              }
            },
          }}
        >
          <div
            style={{
              position: 'fixed',
              left: contextMenuPosition.x,
              top: contextMenuPosition.y,
              width: 0,
              height: 0,
            }}
          />
        </Dropdown>
      )}

      {/* 连线模式提示条 */}
      {isDrawingEdge && (
        <div
          style={{
            position: 'fixed',
            top: 12,
            left: '50%',
            transform: 'translateX(-50%)',
            zIndex: 1000,
            background: '#1677ff',
            color: '#fff',
            padding: '8px 24px',
            borderRadius: 6,
            fontSize: 14,
            boxShadow: '0 2px 8px rgba(22,119,255,0.35)',
            display: 'flex',
            alignItems: 'center',
            gap: 8,
          }}
        >
          <LinkOutlined />
          <span>连线模式：从「{contextMenuNode?.label}」拖拽到目标对象以创建关系</span>
          <Button
            size="small"
            type="text"
            style={{ color: '#fff', marginLeft: 8 }}
            onClick={() => setIsDrawingEdge(false)}
          >
            取消
          </Button>
        </div>
      )}
    </div>
  );
}
