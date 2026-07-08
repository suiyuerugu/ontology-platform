import { useState, useEffect, useRef } from 'react';
import {
  Card, Input, Button, Space, Typography, Avatar, Spin, Empty,
  Tooltip, message, Tag, Modal, Divider, Table, Form, Select,
  InputNumber, TimePicker, Popconfirm, Badge, Segmented, Row, Col,
  Upload,
} from 'antd';
import ReactMarkdown from 'react-markdown';
import {
  SendOutlined, RobotOutlined, UserOutlined, DeleteOutlined,
  CopyOutlined, StopOutlined, ClearOutlined, PlusOutlined,
  HistoryOutlined, CheckCircleOutlined, CloseCircleOutlined,
  StarOutlined, ToolOutlined, CalendarOutlined, EditOutlined,
  PlayCircleOutlined, CloseOutlined, ArrowLeftOutlined,
  ClockCircleOutlined, SearchOutlined, ShopOutlined, BookOutlined,
  ThunderboltOutlined, CodeOutlined, FileTextOutlined, DatabaseOutlined,
  PaperClipOutlined, FileOutlined,
} from '@ant-design/icons';
import { getUsername } from '@/utils/auth';
import { listTasks } from '@/api/instantiation';
import { getProviderList } from '@/api/model';
import type { ModelProvider } from '@/types';
import { TracePanel } from '@/components/TracePanel';
import dayjs from 'dayjs';
import weekday from 'dayjs/plugin/weekday';

dayjs.extend(weekday);

const { Text, Paragraph, Title } = Typography;

interface OntologyInfo {
  id: string;
  name: string;
  description?: string;
  ontologyId?: string;
  jenaModelName?: string;
}

interface UploadedFile {
  id: string;
  name: string;
  size: number;
  content: string;
  type: string;
}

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

interface ChatMessage {
  id: string;
  role: 'user' | 'assistant' | 'system';
  content: string;
  timestamp: string;
  thinkingContent?: string; // 思维链内容
  status?: 'pending' | 'thinking' | 'streaming' | 'done' | 'cancelled' | 'error'; // 消息状态
  traceEvents?: TraceEvent[]; // 执行轨迹事件
}

interface ChatSession {
  id: string;
  title: string;
  messages: ChatMessage[];
  hermesSessionId?: string;
  createdAt: string;
  currentTaskId?: string; // 当前正在执行的任务ID
}

interface ScheduleTask {
  id: string;
  name: string;
  executionCount: 'single' | 'multiple';
  frequency: 'hourly' | 'daily' | 'weekly' | 'monthly';
  hourInterval?: number;
  weeklyDay?: number;
  monthlyDay?: number;
  executionTime: string;
  command?: string;
  status: 'active' | 'paused' | 'completed' | 'running';
  nextRun: string;
  lastRun?: string;
  runCount: number;
  createdAt: string;
}

interface TaskExecutionLog {
  taskId: string;
  taskName: string;
  status: 'success' | 'failed' | 'running';
  message: string;
  executedAt: string;
}

interface Skill {
  id: string;
  name: string;
  description: string;
  tag: string;
  prompt: string;
  isMarket?: boolean;
}

const AGENT_API_BASE = '/ontomind/agent';
const STORAGE_KEY = 'hermes_sessions';
const ACTIVE_SESSION_KEY = 'hermes_active_session';
const SCHEDULE_STORAGE_KEY = 'hermes_schedules';
const EXECUTION_LOG_KEY = 'hermes_execution_logs';
const MY_SKILLS_KEY = 'hermes_my_skills';

const WEEKDAY_OPTIONS = [
  { value: 0, label: '周日' },
  { value: 1, label: '周一' },
  { value: 2, label: '周二' },
  { value: 3, label: '周三' },
  { value: 4, label: '周四' },
  { value: 5, label: '周五' },
  { value: 6, label: '周六' },
];

const MONTHLY_DAY_OPTIONS = Array.from({ length: 31 }, (_, i) => ({ value: i + 1, label: `${i + 1}号` }));

// 技能市场数据
const SKILL_MARKET: Skill[] = [
  {
    id: 'skill_ontomind_kb',
    name: '本体知识库访问',
    tag: 'MCP工具',
    description: '访问 OntoMind 本体知识库，执行 SPARQL 查询、获取本体结构、搜索概念、查看实例详情。选择知识库后自动启用。',
    prompt: '你是一个本体知识库助手，通过 MCP 工具访问 OntoMind 平台的本体知识库。能够执行 SPARQL 查询、探索本体结构、搜索概念、获取实例详情等操作。',
    isMarket: true,
  },
  {
    id: 'skill_1',
    name: '本体提取助手',
    tag: '本体建模',
    description: '从非结构化文档中自动提取本体概念、属性和关系，生成OWL/TTL格式的本体文件。',
    prompt: '你是一个本体提取专家。请根据用户提供的文档内容，识别其中的关键概念、属性和关系，并按照OWL本体规范生成结构化的本体描述。输出应包括：类定义、属性定义、关系定义。',
    isMarket: true,
  },
  {
    id: 'skill_2',
    name: 'SPARQL查询生成器',
    tag: '查询构建',
    description: '将自然语言问题转换为SPARQL查询语句，支持复杂的多条件查询和聚合操作。',
    prompt: '你是一个SPARQL专家。请将用户的自然语言问题转换为有效的SPARQL查询语句。确保查询语法正确，并解释查询的逻辑结构。',
    isMarket: true,
  },
  {
    id: 'skill_3',
    name: '数据映射配置',
    tag: '数据集成',
    description: '自动生成数据源到本体的映射配置，支持JDBC、REST、文件等多种数据源类型。',
    prompt: '你是一个数据集成专家。请根据用户提供的数据源结构和本体定义，生成数据映射配置。映射配置应包含字段对应关系、数据类型转换规则、以及必要的数据清洗逻辑。',
    isMarket: true,
  },
  {
    id: 'skill_4',
    name: '知识图谱可视化',
    tag: '可视化',
    description: '将本体知识转换为可视化图表，支持力导向图、树状图等多种布局方式。',
    prompt: '你是一个知识图谱可视化专家。请根据用户提供的数据，生成适合的可视化方案。提供节点样式、边的样式、布局算法等配置建议。',
    isMarket: true,
  },
  {
    id: 'skill_5',
    name: '智能问答助手',
    tag: '对话交互',
    description: '基于本体知识库回答用户问题，支持多轮对话和上下文理解。',
    prompt: '你是一个智能问答助手，拥有丰富的本体知识。请基于用户的问题，提供准确、详细的回答。如果问题涉及本体概念，请解释其在知识图谱中的位置和关联。',
    isMarket: true,
  },
  {
    id: 'skill_6',
    name: '文档摘要生成',
    tag: '文本处理',
    description: '对长文档进行智能摘要，提取关键信息和核心观点。',
    prompt: '你是一个文档摘要专家。请对用户提供的文档进行摘要，提取关键信息、核心观点和重要结论。摘要应简洁明了，保留原文的核心价值。',
    isMarket: true,
  },
  {
    id: 'skill_7',
    name: '代码生成助手',
    tag: '开发工具',
    description: '根据需求描述自动生成代码，支持Python、Java、JavaScript等多种语言。',
    prompt: '你是一个代码生成专家。请根据用户的需求描述，生成高质量的代码实现。代码应包含必要的注释、错误处理和单元测试示例。',
    isMarket: true,
  },
  {
    id: 'skill_8',
    name: '数据分析报告',
    tag: '数据分析',
    description: '对数据进行深度分析，生成包含图表和洞察的分析报告。',
    prompt: '你是一个数据分析专家。请对用户提供的数据进行深入分析，识别趋势、异常和模式。输出应包含数据概览、关键发现、可视化建议和行动建议。',
    isMarket: true,
  },
];

// 技能标签列表（包含 Hermes 技能分类）
const SKILL_TAGS = ['全部', 'MCP工具', 'autonomous-ai-agents', 'creative', 'data-science', 'devops', 'email', 'gaming', 'github', 'leisure', 'mcp', 'media', 'mlops', 'note-taking', 'productivity', 'red-teaming', 'research', 'smart-home', 'software-development', '本体建模', '查询构建', '数据集成', '可视化', '对话交互', '文本处理', '开发工具', '数据分析', '其他'];

export default function OntologyAgentPage() {
  const [sessions, setSessions] = useState<ChatSession[]>(() => {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      return raw ? JSON.parse(raw) : [];
    } catch { return []; }
  });
  const [activeSessionId, setActiveSessionId] = useState<string | null>(() => {
    try { return localStorage.getItem(ACTIVE_SESSION_KEY); }
    catch { return null; }
  });
  const [inputValue, setInputValue] = useState('');
  const [loading, setLoading] = useState(false);
  const [hermesStatus, setHermesStatus] = useState<{ available: boolean; version?: string; error?: string } | null>(null);
  const [currentTaskId, setCurrentTaskId] = useState<string | null>(null); // 当前任务ID
  const [taskStatus, setTaskStatus] = useState<'idle' | 'thinking' | 'streaming' | 'cancelling'>('idle'); // 任务状态

  // 本体相关状态
  const [ontologies, setOntologies] = useState<OntologyInfo[]>([]);
  const [selectedOntologyIds, setSelectedOntologyIds] = useState<string[]>([]);

  // 模型选择状态
  const [activeProviders, setActiveProviders] = useState<ModelProvider[]>([]);
  const [selectedModelKey, setSelectedModelKey] = useState<string>('');

  // 文件上传状态
  const [uploadedFiles, setUploadedFiles] = useState<UploadedFile[]>([]);
  const fileInputRef = useRef<HTMLInputElement>(null);

  // 功能模态框状态
  const [featureModalOpen, setFeatureModalOpen] = useState(false);

  // 右侧面板模式
  const [rightPanelMode, setRightPanelMode] = useState<'chat' | 'schedule' | 'skill'>('chat');

  // 日程管理状态
  const [scheduleTasks, setScheduleTasks] = useState<ScheduleTask[]>(() => {
    try {
      const raw = localStorage.getItem(SCHEDULE_STORAGE_KEY);
      return raw ? JSON.parse(raw) : [];
    } catch { return []; }
  });
  const [executionLogs, setExecutionLogs] = useState<TaskExecutionLog[]>(() => {
    try {
      const raw = localStorage.getItem(EXECUTION_LOG_KEY);
      return raw ? JSON.parse(raw) : [];
    } catch { return []; }
  });
  const [scheduleModalOpen, setScheduleModalOpen] = useState(false);
  const [editingTask, setEditingTask] = useState<ScheduleTask | null>(null);
  const [scheduleForm] = Form.useForm();

  // 技能管理状态
  const [mySkills, setMySkills] = useState<Skill[]>(() => {
    try {
      const raw = localStorage.getItem(MY_SKILLS_KEY);
      return raw ? JSON.parse(raw) : [];
    } catch { return []; }
  });
  const [skillSearchValue, setSkillSearchValue] = useState('');
  const [skillFilter, setSkillFilter] = useState('全部');
  const [skillTab, setSkillTab] = useState<'my' | 'market' | 'hermes'>('my');
  const [hermesSkills, setHermesSkills] = useState<Skill[]>([]);

  const frequency = Form.useWatch('frequency', scheduleForm);
  const executionCount = Form.useWatch('executionCount', scheduleForm);

  const messagesEndRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<any>(null);

  const activeSession = sessions.find(s => s.id === activeSessionId);

  // 持久化
  useEffect(() => {
    try { localStorage.setItem(STORAGE_KEY, JSON.stringify(sessions)); } catch { /* */ }
  }, [sessions]);

  useEffect(() => {
    try {
      if (activeSessionId) localStorage.setItem(ACTIVE_SESSION_KEY, activeSessionId);
      else localStorage.removeItem(ACTIVE_SESSION_KEY);
    } catch { /* */ }
  }, [activeSessionId]);

  useEffect(() => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [activeSession?.messages]);

  useEffect(() => {
    fetch(`${AGENT_API_BASE}/hermes/status`)
      .then(r => r.json())
      .then(data => setHermesStatus(data))
      .catch(() => setHermesStatus({ available: false, error: '服务连接失败' }));
  }, []);

  // 获取 Hermes 技能列表
  useEffect(() => {
    const fetchHermesSkills = async () => {
      try {
        const response = await fetch(`${AGENT_API_BASE}/hermes/skills`);
        if (response.ok) {
          const data = await response.json();
          // 转换为 Skill 格式，使用后端返回的真实描述
          const skills: Skill[] = data.map((s: any) => ({
            id: `hermes_${s.name}`,
            name: s.name,
            description: s.description || `Hermes ${s.category} 技能`,
            tag: s.category || '其他',
            prompt: `使用 Hermes ${s.name} 技能执行任务`,
            isMarket: false,
          }));
          setHermesSkills(skills);
        }
      } catch (error) {
        console.error('获取 Hermes 技能失败:', error);
      }
    };
    fetchHermesSkills();
  }, []);

  // 获取已实例化的本体知识库列表
  useEffect(() => {
    const fetchOntologies = async () => {
      try {
        const tasks = await listTasks();
        // 筛选已完成的实例化任务
        const completedTasks = (tasks || []).filter((t: any) => t.status === 'COMPLETED');
        const list: OntologyInfo[] = completedTasks.map((t: any) => ({
          id: t.jenaModelName || t.id,
          name: t.name || '未命名知识库',
          description: t.description,
          ontologyId: t.ontologyId,
          jenaModelName: t.jenaModelName,
        }));
        console.log(`获取已实例化知识库: ${list.length} 个`);
        setOntologies(list);
      } catch (error) {
        console.error('获取知识库列表失败:', error);
      }
    };
    fetchOntologies();
  }, []);

  // 获取可用的模型列表
  useEffect(() => {
    const loadActiveProviders = async () => {
      try {
        const allProviders = await getProviderList();
        const active = (allProviders || []).filter(p => p.status?.toUpperCase() === 'ACTIVE');
        setActiveProviders(active);
        // 默认选中第一个有模型的 provider 的第一个模型
        if (active.length > 0 && !selectedModelKey) {
          const firstWithModels = active.find(p => p.models?.length > 0);
          if (firstWithModels?.models?.[0]) {
            setSelectedModelKey(`${firstWithModels.id}::${firstWithModels.models[0].modelId}`);
          }
        }
      } catch (error) {
        console.error('获取模型列表失败:', error);
      }
    };
    loadActiveProviders();
  }, []);

  useEffect(() => {
    try { localStorage.setItem(SCHEDULE_STORAGE_KEY, JSON.stringify(scheduleTasks)); } catch { /* */ }
  }, [scheduleTasks]);

  useEffect(() => {
    try { localStorage.setItem(EXECUTION_LOG_KEY, JSON.stringify(executionLogs)); } catch { /* */ }
  }, [executionLogs]);

  useEffect(() => {
    try { localStorage.setItem(MY_SKILLS_KEY, JSON.stringify(mySkills)); } catch { /* */ }
  }, [mySkills]);

  // 定时任务自动触发
  useEffect(() => {
    const checkAndExecuteTasks = async () => {
      const now = new Date();
      const currentTime = `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`;

      for (const task of scheduleTasks) {
        if (task.status !== 'active') continue;
        const shouldExecute = task.executionTime === currentTime && isTimeToExecute(task, now);
        if (shouldExecute) {
          await handleAutoExecuteTask(task);
        }
      }
    };

    const isTimeToExecute = (task: ScheduleTask, now: Date): boolean => {
      const lastRun = task.lastRun ? new Date(task.lastRun) : null;
      const today = now.toDateString();

      switch (task.frequency) {
        case 'hourly':
          if (lastRun) {
            const hoursSinceLastRun = (now.getTime() - lastRun.getTime()) / (1000 * 60 * 60);
            return hoursSinceLastRun >= (task.hourInterval || 1);
          }
          return true;
        case 'daily':
          return !lastRun || lastRun.toDateString() !== today;
        case 'weekly':
          if (now.getDay() === task.weeklyDay) {
            return !lastRun || lastRun.toDateString() !== today;
          }
          return false;
        case 'monthly':
          if (now.getDate() === task.monthlyDay) {
            return !lastRun || lastRun.toDateString() !== today;
          }
          return false;
        default:
          return false;
      }
    };

    const handleAutoExecuteTask = async (task: ScheduleTask) => {
      // 检查是否选择了模型
      if (!selectedModelKey) {
        message.warning('请先选择模型');
        return;
      }
      setRightPanelMode('chat');
      setScheduleTasks(prev => prev.map(t => t.id === task.id ? { ...t, status: 'running' } : t));

      let sessionId = activeSessionId;
      if (!sessionId) {
        const newSession: ChatSession = {
          id: `sess_${Date.now()}`,
          title: task.name.slice(0, 30) || '定时任务执行',
          createdAt: new Date().toISOString(),
          messages: [],
        };
        setSessions(prev => [newSession, ...prev]);
        setActiveSessionId(newSession.id);
        sessionId = newSession.id;
      }

      const taskMessage = task.command
        ? `【定时任务自动执行】${task.name}\n\n${task.command}`
        : `【定时任务自动执行】${task.name}\n\n请执行该定时任务。`;

      const userMsg: ChatMessage = {
        id: `m_${Date.now()}`,
        role: 'user',
        content: taskMessage,
        timestamp: new Date().toISOString(),
      };

      setSessions(prev => prev.map(s => s.id === sessionId ? { ...s, messages: [...s.messages, userMsg] } : s));

      const assistantMsgId = `m_${Date.now() + 1}`;
      const assistantMsg: ChatMessage = {
        id: assistantMsgId,
        role: 'assistant',
        content: '',
        timestamp: new Date().toISOString(),
      };
      setSessions(prev => prev.map(s => s.id === sessionId ? { ...s, messages: [...s.messages, assistantMsg] } : s));

      const log: TaskExecutionLog = {
        taskId: task.id,
        taskName: task.name,
        status: 'running',
        message: '定时自动执行中...',
        executedAt: new Date().toISOString(),
      };
      setExecutionLogs(prev => [log, ...prev]);

      try {
        const response = await fetch(`${AGENT_API_BASE}/hermes/chat`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            message: taskMessage,
            ontology_ids: selectedOntologyIds.length > 0 ? selectedOntologyIds : undefined,
            model: selectedModelKey || undefined,
          }),
        });

        if (!response.ok) {
          const err = await response.json().catch(() => ({}));
          throw new Error(err.detail || `HTTP ${response.status}`);
        }

        const data = await response.json();

        setSessions(prev => prev.map(s => s.id === sessionId ? {
          ...s,
          messages: s.messages.map(m => m.id === assistantMsgId ? { ...m, content: data.reply } : m),
        } : s));

        setScheduleTasks(prev => prev.map(t => t.id === task.id ? {
          ...t,
          status: 'active',
          lastRun: new Date().toISOString(),
          runCount: (t.runCount || 0) + 1,
          nextRun: calculateNextRun(t),
        } : t));

        setExecutionLogs(prev => prev.map(l => l.taskId === task.id && l.status === 'running' ? {
          ...l,
          status: 'success',
          message: '自动执行完成',
        } : l));

      } catch (err: any) {
        setSessions(prev => prev.map(s => s.id === sessionId ? {
          ...s,
          messages: s.messages.map(m => m.id === assistantMsgId ? {
            ...m,
            content: `定时任务执行失败: ${err.message}`,
          } : m),
        } : s));

        setScheduleTasks(prev => prev.map(t => t.id === task.id ? { ...t, status: 'active' } : t));

        setExecutionLogs(prev => prev.map(l => l.taskId === task.id && l.status === 'running' ? {
          ...l,
          status: 'failed',
          message: `执行失败: ${err.message}`,
        } : l));
      }
    };

    const interval = setInterval(checkAndExecuteTasks, 60000);
    return () => clearInterval(interval);
  }, [scheduleTasks, activeSessionId]);

  // 日程管理函数
  const handleOpenSchedule = () => {
    setRightPanelMode('schedule');
  };

  const handleBackToChat = () => {
    setRightPanelMode('chat');
  };

  const handleCreateSchedule = () => {
    setEditingTask(null);
    scheduleForm.resetFields();
    scheduleForm.setFieldsValue({
      executionCount: 'multiple',
      frequency: 'daily',
      executionTime: dayjs('09:00', 'HH:mm'),
    });
    setScheduleModalOpen(true);
  };

  const handleEditSchedule = (task: ScheduleTask) => {
    setEditingTask(task);
    scheduleForm.setFieldsValue({
      name: task.name,
      executionCount: task.executionCount,
      frequency: task.frequency,
      hourInterval: task.hourInterval,
      weeklyDay: task.weeklyDay,
      monthlyDay: task.monthlyDay,
      executionTime: dayjs(task.executionTime, 'HH:mm'),
      command: task.command,
    });
    setScheduleModalOpen(true);
  };

  const generateRuleDescription = (task: ScheduleTask): string => {
    switch (task.frequency) {
      case 'hourly':
        return `每隔 ${task.hourInterval || 1} 小时执行一次`;
      case 'daily':
        return '每天执行一次';
      case 'weekly':
        const dayName = WEEKDAY_OPTIONS.find(d => d.value === task.weeklyDay)?.label || '周一';
        return `每${dayName}执行一次`;
      case 'monthly':
        return `每月 ${task.monthlyDay || 1} 号执行一次`;
      default:
        return '未知规则';
    }
  };

  const calculateNextRun = (task: Partial<ScheduleTask>): string => {
    const now = new Date();
    const time = task.executionTime || '09:00';
    const [hours, minutes] = time.split(':').map(Number);

    const next = new Date();
    next.setHours(hours, minutes, 0, 0);

    switch (task.frequency) {
      case 'hourly':
        const interval = task.hourInterval || 1;
        next.setTime(now.getTime() + interval * 60 * 60 * 1000);
        break;
      case 'daily':
        if (next <= now) next.setDate(next.getDate() + 1);
        break;
      case 'weekly':
        const targetDay = task.weeklyDay ?? 1;
        const currentDay = now.getDay();
        const daysUntil = (targetDay - currentDay + 7) % 7 || 7;
        next.setDate(now.getDate() + daysUntil);
        break;
      case 'monthly':
        const targetDate = task.monthlyDay || 1;
        next.setDate(targetDate);
        if (next <= now) next.setMonth(next.getMonth() + 1);
        break;
    }

    return next.toISOString();
  };

  const handleSaveSchedule = async () => {
    try {
      const values = await scheduleForm.validateFields();
      const executionTime = values.executionTime?.format('HH:mm') || '09:00';

      const taskData: Partial<ScheduleTask> = {
        name: values.name,
        executionCount: values.executionCount,
        frequency: values.frequency,
        hourInterval: values.frequency === 'hourly' ? values.hourInterval : undefined,
        weeklyDay: values.frequency === 'weekly' ? values.weeklyDay : undefined,
        monthlyDay: values.frequency === 'monthly' ? values.monthlyDay : undefined,
        executionTime,
        command: values.command,
      };

      if (editingTask) {
        setScheduleTasks(prev => prev.map(t => t.id === editingTask.id ? {
          ...t,
          ...taskData,
          nextRun: calculateNextRun({ ...t, ...taskData }),
        } : t));
        message.success('日程已更新');
      } else {
        const newTask: ScheduleTask = {
          id: `task_${Date.now()}`,
          name: values.name,
          executionCount: values.executionCount,
          frequency: values.frequency,
          hourInterval: values.frequency === 'hourly' ? values.hourInterval : undefined,
          weeklyDay: values.frequency === 'weekly' ? values.weeklyDay : undefined,
          monthlyDay: values.frequency === 'monthly' ? values.monthlyDay : undefined,
          executionTime,
          command: values.command,
          status: 'active',
          nextRun: calculateNextRun(taskData),
          runCount: 0,
          createdAt: new Date().toISOString(),
        };
        setScheduleTasks(prev => [newTask, ...prev]);
        message.success('日程已创建');
      }
      setScheduleModalOpen(false);
    } catch (error) { /* */ }
  };

  const handleExecuteNow = async (task: ScheduleTask) => {
    // 检查是否选择了模型
    if (!selectedModelKey) {
      message.warning('请先选择模型');
      return;
    }
    setRightPanelMode('chat');
    setScheduleTasks(prev => prev.map(t => t.id === task.id ? { ...t, status: 'running' } : t));

    let sessionId = activeSessionId;
    if (!sessionId) {
      const newSession: ChatSession = {
        id: `sess_${Date.now()}`,
        title: task.name.slice(0, 30) || '定时任务执行',
        createdAt: new Date().toISOString(),
        messages: [],
      };
      setSessions(prev => [newSession, ...prev]);
      setActiveSessionId(newSession.id);
      sessionId = newSession.id;
    }

    const taskMessage = task.command
      ? `【定时任务执行】${task.name}\n\n${task.command}`
      : `【定时任务执行】${task.name}\n\n请执行该定时任务。`;

    const userMsg: ChatMessage = {
      id: `m_${Date.now()}`,
      role: 'user',
      content: taskMessage,
      timestamp: new Date().toISOString(),
    };

    const currentSession = sessions.find(s => s.id === sessionId);
    setSessions(prev => prev.map(s => s.id === sessionId ? { ...s, messages: [...s.messages, userMsg] } : s));
    setLoading(true);

    const assistantMsgId = `m_${Date.now() + 1}`;
    const assistantMsg: ChatMessage = {
      id: assistantMsgId,
      role: 'assistant',
      content: '',
      timestamp: new Date().toISOString(),
    };
    setSessions(prev => prev.map(s => s.id === sessionId ? { ...s, messages: [...s.messages, assistantMsg] } : s));

    const log: TaskExecutionLog = {
      taskId: task.id,
      taskName: task.name,
      status: 'running',
      message: '正在执行任务...',
      executedAt: new Date().toISOString(),
    };
    setExecutionLogs(prev => [log, ...prev]);

    try {
      const response = await fetch(`${AGENT_API_BASE}/hermes/chat`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          message: taskMessage,
          session_id: currentSession?.hermesSessionId || undefined,
          ontology_ids: selectedOntologyIds.length > 0 ? selectedOntologyIds : undefined,
          model: selectedModelKey || undefined,
        }),
      });

      if (!response.ok) {
        const err = await response.json().catch(() => ({}));
        throw new Error(err.detail || `HTTP ${response.status}`);
      }

      const data = await response.json();

      setSessions(prev => prev.map(s => s.id === sessionId ? {
        ...s,
        hermesSessionId: data.session_id,
        messages: s.messages.map(m => m.id === assistantMsgId ? { ...m, content: data.reply } : m),
      } : s));

      setScheduleTasks(prev => prev.map(t => t.id === task.id ? {
        ...t,
        status: 'active',
        lastRun: new Date().toISOString(),
        runCount: (t.runCount || 0) + 1,
        nextRun: calculateNextRun(t),
      } : t));

      setExecutionLogs(prev => prev.map(l => l.taskId === task.id && l.status === 'running' ? {
        ...l,
        status: 'success',
        message: '执行完成',
      } : l));

    } catch (err: any) {
      const errMsg = `任务执行失败: ${err.message}\n\n请检查：\n1. Agent 服务是否已启动\n2. Hermes 是否已安装并可用`;
      setSessions(prev => prev.map(s => s.id === sessionId ? {
        ...s,
        messages: s.messages.map(m => m.id === assistantMsgId ? { ...m, content: errMsg } : m),
      } : s));

      setScheduleTasks(prev => prev.map(t => t.id === task.id ? { ...t, status: 'active' } : t));

      setExecutionLogs(prev => prev.map(l => l.taskId === task.id && l.status === 'running' ? {
        ...l,
        status: 'failed',
        message: `执行失败: ${err.message}`,
      } : l));
    } finally {
      setLoading(false);
    }
  };

  const handleDeleteTask = (taskId: string) => {
    setScheduleTasks(prev => prev.filter(t => t.id !== taskId));
    message.success('任务已删除');
  };

  // 技能管理函数
  const handleOpenSkill = () => {
    setRightPanelMode('skill');
  };

  // 添加技能到我的技能
  const handleAddSkill = (skill: Skill) => {
    if (mySkills.find(s => s.id === skill.id)) {
      message.info('该技能已在您的技能列表中');
      return;
    }
    setMySkills(prev => [...prev, { ...skill, isMarket: false }]);
    message.success(`已添加技能：${skill.name}`);
  };

  // 使用技能（我的技能板块）
  const handleUseSkill = (skill: Skill) => {
    // 切换到聊天模式
    setRightPanelMode('chat');

    // 确保有活动会话
    let sessionId = activeSessionId;
    if (!sessionId) {
      const newSession: ChatSession = {
        id: `sess_${Date.now()}`,
        title: skill.name,
        createdAt: new Date().toISOString(),
        messages: [],
      };
      setSessions(prev => [newSession, ...prev]);
      setActiveSessionId(newSession.id);
      sessionId = newSession.id;
    }

    // 构建简洁的技能使用消息（仅显示技能名称，智能体通过hermes调用skill执行）
    const skillMessage = `使用【${skill.name}】技能：`;

    // 设置输入框内容
    setInputValue(skillMessage);

    // 聚焦输入框
    setTimeout(() => {
      inputRef.current?.focus();
    }, 100);

    message.success(`已加载技能：${skill.name}`);
  };

  const handleRemoveMySkill = (skillId: string) => {
    setMySkills(prev => prev.filter(s => s.id !== skillId));
    message.success('已从我的技能中移除');
  };

  // 过滤技能
  const getFilteredSkills = (skills: Skill[]) => {
    return skills.filter(skill => {
      const matchesSearch = skill.name.toLowerCase().includes(skillSearchValue.toLowerCase()) ||
        skill.description.toLowerCase().includes(skillSearchValue.toLowerCase());
      const matchesTag = skillFilter === '全部' || skill.tag === skillFilter || (skillFilter === '其他' && !SKILL_TAGS.slice(1, -1).includes(skill.tag));
      return matchesSearch && matchesTag;
    });
  };

  // 从消息中解析技能
  const parseSkillsFromMessage = (msg: string): { cleanedMessage: string; skills: string[] } => {
    const pattern = /使用【([^】]+)】技能[：:]/;
    const match = msg.match(pattern);
    if (match) {
      const skillsStr = match[1];
      const skills = skillsStr.split(',').map(s => s.trim()).filter(s => s);
      const cleanedMessage = msg.replace(pattern, '').trim();
      return { cleanedMessage, skills };
    }
    return { cleanedMessage: msg, skills: [] };
  };

  // 文件上传处理
  const handleFileUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const files = e.target.files;
    if (!files || files.length === 0) return;

    for (const file of files) {
      try {
        const content = await readFileContent(file);
        const uploadedFile: UploadedFile = {
          id: `file_${Date.now()}_${Math.random().toString(36).slice(2)}`,
          name: file.name,
          size: file.size,
          content,
          type: file.type || 'text/plain',
        };
        setUploadedFiles(prev => [...prev, uploadedFile]);
        message.success(`文件 "${file.name}" 已上传`);
      } catch (error) {
        message.error(`文件 "${file.name}" 读取失败`);
      }
    }
    // 清空 input 以允许再次上传相同文件
    if (fileInputRef.current) {
      fileInputRef.current.value = '';
    }
  };

  // 读取文件内容
  const readFileContent = async (file: File): Promise<string> => {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => {
        const result = reader.result as string;
        resolve(result);
      };
      reader.onerror = () => reject(new Error('文件读取失败'));
      reader.readAsText(file);
    });
  };

  // 移除已上传文件
  const handleRemoveFile = (fileId: string) => {
    setUploadedFiles(prev => prev.filter(f => f.id !== fileId));
    message.success('文件已移除');
  };

  // 构建包含文件内容的完整消息
  const buildMessageWithFiles = (originalMessage: string): string => {
    if (uploadedFiles.length === 0) return originalMessage;

    const fileContents = uploadedFiles.map(f => {
      const truncatedContent = f.content.length > 5000
        ? f.content.slice(0, 5000) + '\n...（内容过长，已截断）'
        : f.content;
      return `【文件: ${f.name}】\n${truncatedContent}`;
    }).join('\n\n');

    return `${originalMessage}\n\n--- 用户上传的文件内容 ---\n${fileContents}`;
  };

  const handleSend = async () => {
    if (!inputValue.trim() || loading) return;

    // 检查是否选择了模型
    if (!selectedModelKey) {
      message.warning('请先选择模型');
      return;
    }

    let sessionId = activeSessionId;
    if (!sessionId) sessionId = createSession(inputValue.slice(0, 20));

    // 解析技能
    const { cleanedMessage, skills } = parseSkillsFromMessage(inputValue);
    const isUsingSkill = skills.length > 0;

    // 构建包含文件内容的完整消息
    const fullMessage = buildMessageWithFiles(inputValue);

    // 显示给用户的消息（不包含文件内容，只显示文件名）
    const displayMessage = uploadedFiles.length > 0
      ? `${inputValue}\n\n📎 已上传文件: ${uploadedFiles.map(f => f.name).join(', ')}`
      : inputValue;

    const userMsg: ChatMessage = { id: `m_${Date.now()}`, role: 'user', content: displayMessage, timestamp: new Date().toISOString() };
    const currentSession = sessions.find(s => s.id === sessionId);
    setSessions(prev => prev.map(s => s.id === sessionId ? { ...s, messages: [...s.messages, userMsg] } : s));
    setInputValue('');
    // 发送后清空已上传文件
    setUploadedFiles([]);
    setLoading(true);
    setTaskStatus('thinking');

    const assistantMsgId = `m_${Date.now() + 1}`;
    const assistantMsg: ChatMessage = {
      id: assistantMsgId,
      role: 'assistant',
      content: '',
      timestamp: new Date().toISOString(),
      status: 'thinking',
      thinkingContent: '',
    };
    setSessions(prev => prev.map(s => s.id === sessionId ? { ...s, messages: [...s.messages, assistantMsg] } : s));

    try {
      // 使用流式 API
      const response = await fetch(`${AGENT_API_BASE}/hermes/chat/stream`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          message: fullMessage,
          session_id: currentSession?.hermesSessionId || undefined,
          skills: isUsingSkill ? skills : undefined,
          ontology_ids: selectedOntologyIds.length > 0 ? selectedOntologyIds : undefined,
          model: selectedModelKey || undefined,
        }),
      });

      if (!response.ok) {
        const err = await response.json().catch(() => ({}));
        throw new Error(err.detail || `HTTP ${response.status}`);
      }

      // 获取 task_id
      const taskId = response.headers.get('X-Task-Id');
      if (taskId) {
        setCurrentTaskId(taskId);
      }

      // 处理 SSE 流
      const reader = response.body?.getReader();
      const decoder = new TextDecoder();
      let buffer = '';
      let hermesSessionId: string | null = null;

      if (reader) {
        while (true) {
          const { done, value } = await reader.read();
          if (done) break;

          buffer += decoder.decode(value, { stream: true });
          const lines = buffer.split('\n');
          buffer = lines.pop() || '';

          for (const line of lines) {
            if (!line.trim()) continue;

            try {
              const event = JSON.parse(line);

              switch (event.type) {
                case 'thinking':
                  setTaskStatus('thinking');
                  // 更新思维链内容
                  setSessions(prev => prev.map(s => s.id === sessionId ? {
                    ...s,
                    messages: s.messages.map(m => m.id === assistantMsgId ? {
                      ...m,
                      status: 'thinking',
                      thinkingContent: (m.thinkingContent || '') + event.content + '\n',
                    } : m),
                  } : s));
                  break;

                case 'content':
                  setTaskStatus('streaming');
                  // 更新回复内容
                  setSessions(prev => prev.map(s => s.id === sessionId ? {
                    ...s,
                    messages: s.messages.map(m => m.id === assistantMsgId ? {
                      ...m,
                      status: 'streaming',
                      content: m.content + event.content + '\n',
                    } : m),
                  } : s));
                  break;

                case 'session_id':
                  hermesSessionId = event.session_id;
                  break;

                case 'trace':
                  // 处理trace事件
                  if (event.event) {
                    setSessions(prev => prev.map(s => s.id === sessionId ? {
                      ...s,
                      messages: s.messages.map(m => m.id === assistantMsgId ? {
                        ...m,
                        traceEvents: [...(m.traceEvents || []), event.event],
                      } : m),
                    } : s));
                  }
                  break;

                case 'cancelled':
                  setSessions(prev => prev.map(s => s.id === sessionId ? {
                    ...s,
                    messages: s.messages.map(m => m.id === assistantMsgId ? {
                      ...m,
                      status: 'cancelled',
                      content: '任务已取消',
                    } : m),
                  } : s));
                  setTaskStatus('idle');
                  setCurrentTaskId(null);
                  break;

                case 'done':
                  // 完成
                  setSessions(prev => prev.map(s => s.id === sessionId ? {
                    ...s,
                    hermesSessionId: hermesSessionId || s.hermesSessionId,
                    currentTaskId: undefined,
                    messages: s.messages.map(m => m.id === assistantMsgId ? {
                      ...m,
                      status: 'done',
                      content: event.content || m.content,
                    } : m),
                  } : s));
                  setTaskStatus('idle');
                  setCurrentTaskId(null);
                  break;

                case 'error':
                  setSessions(prev => prev.map(s => s.id === sessionId ? {
                    ...s,
                    messages: s.messages.map(m => m.id === assistantMsgId ? {
                      ...m,
                      status: 'error',
                      content: `错误: ${event.message}`,
                    } : m),
                  } : s));
                  setTaskStatus('idle');
                  setCurrentTaskId(null);
                  break;
              }
            } catch (parseError) {
              // 忽略解析错误，继续处理
              console.warn('SSE 解析错误:', parseError, line);
            }
          }
        }
      }

      if (!currentSession?.messages?.length) {
        setSessions(prev => prev.map(s => s.id === sessionId ? { ...s, title: inputValue.slice(0, 30) } : s));
      }
    } catch (err: any) {
      const errMsg = `请求失败: ${err.message}\n\n请检查：\n1. Agent 服务是否已启动\n2. Hermes 是否已安装并可用`;
      setSessions(prev => prev.map(s => s.id === sessionId ? {
        ...s,
        messages: s.messages.map(m => m.id === assistantMsgId ? { ...m, status: 'error', content: errMsg } : m),
      } : s));
      setTaskStatus('idle');
      setCurrentTaskId(null);
    } finally {
      setLoading(false);
      inputRef.current?.focus();
    }
  };

  // 取消任务
  const handleCancelTask = async () => {
    if (!currentTaskId) return;

    setTaskStatus('cancelling');
    try {
      const response = await fetch(`${AGENT_API_BASE}/hermes/cancel/${currentTaskId}`, {
        method: 'POST',
      });
      if (response.ok) {
        message.info('正在取消任务...');
        setCurrentTaskId(null);
        setTaskStatus('idle');
      } else {
        message.error('取消任务失败');
        setTaskStatus('idle');
      }
    } catch (error) {
      console.error('取消任务失败:', error);
      message.error('取消任务失败');
      setTaskStatus('idle');
    }
  };

  const createSession = (title?: string) => {
    const newSession: ChatSession = {
      id: `sess_${Date.now()}`, title: title || '新对话', createdAt: new Date().toISOString(), messages: [],
    };
    setSessions(prev => [newSession, ...prev]);
    setActiveSessionId(newSession.id);
    return newSession.id;
  };

  const deleteSession = (sessionId: string) => {
    setSessions(prev => prev.filter(s => s.id !== sessionId));
    if (activeSessionId === sessionId) setActiveSessionId(sessions.find(s => s.id !== sessionId)?.id || null);
  };

  const clearMessages = () => {
    if (!activeSessionId) return;
    setSessions(prev => prev.map(s => s.id === activeSessionId ? { ...s, messages: [], hermesSessionId: undefined } : s));
    message.success('对话已清空');
  };

  const handleKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); handleSend(); }
  };

  const copyMessage = (content: string) => {
    navigator.clipboard.writeText(content);
    message.success('已复制');
  };

  const username = getUsername() || '用户';

  // 获取技能标签颜色
  const getTagColor = (tag: string): string => {
    const colors: Record<string, string> = {
      // OntoMind 平台分类
      'MCP工具': 'gold',
      '本体建模': 'purple',
      '查询构建': 'blue',
      '数据集成': 'green',
      '可视化': 'cyan',
      '对话交互': 'orange',
      '文本处理': 'magenta',
      '开发工具': 'geekblue',
      '数据分析': 'volcano',
      // Hermes 技能分类
      'autonomous-ai-agents': 'purple',
      'creative': 'magenta',
      'data-science': 'blue',
      'devops': 'green',
      'email': 'cyan',
      'gaming': 'orange',
      'github': 'geekblue',
      'leisure': 'lime',
      'mcp': 'gold',
      'media': 'pink',
      'mlops': 'volcano',
      'note-taking': 'cyan',
      'productivity': 'green',
      'red-teaming': 'red',
      'research': 'blue',
      'smart-home': 'cyan',
      'software-development': 'geekblue',
    };
    // 空分类或未知分类返回 default
    if (!tag || tag.trim() === '') return 'default';
    return colors[tag] || 'default';
  };

  // 渲染聊天面板内容
  const renderChatContent = () => (
    <>
      <div style={{ flex: 1, overflow: 'auto', padding: '16px 24px' }}>
        {activeSession?.messages.length ? activeSession.messages.map(msg => (
          <div key={msg.id} style={{ display: 'flex', gap: 12, marginBottom: 20, justifyContent: msg.role === 'user' ? 'flex-end' : 'flex-start' }}>
            {msg.role !== 'user' && (
              <Avatar
                icon={msg.role === 'system' ? <CalendarOutlined /> : <RobotOutlined />}
                style={{ background: msg.role === 'system' ? '#faad14' : '#722ed1', flexShrink: 0 }}
              />
            )}
            <div style={{
              maxWidth: '70%', padding: '12px 16px', borderRadius: 12,
              background: msg.role === 'user' ? '#1677ff' : msg.role === 'system' ? '#fffbe6' : '#f5f5f5',
              color: msg.role === 'user' ? '#fff' : 'rgba(0,0,0,0.88)',
              border: msg.role === 'system' ? '1px solid #ffe58f' : 'none',
            }}>
              {/* 任务状态标签 */}
              {msg.role === 'assistant' && msg.status && (
                <div style={{ marginBottom: 8 }}>
                  {msg.status === 'thinking' && <Tag color="processing" icon={<Spin size="small" />}>思考中...</Tag>}
                  {msg.status === 'streaming' && <Tag color="blue" icon={<Spin size="small" />}>输出中...</Tag>}
                  {msg.status === 'done' && <Tag color="success" icon={<CheckCircleOutlined />}>完成</Tag>}
                  {msg.status === 'cancelled' && <Tag color="warning" icon={<CloseCircleOutlined />}>已取消</Tag>}
                  {msg.status === 'error' && <Tag color="error" icon={<CloseCircleOutlined />}>错误</Tag>}
                </div>
              )}

              {/* 思维链内容 */}
              {msg.role === 'assistant' && msg.thinkingContent && msg.thinkingContent.trim() && (
                <div style={{
                  marginBottom: 12,
                  padding: '10px 12px',
                  background: 'rgba(114, 46, 209, 0.08)',
                  borderRadius: 8,
                  borderLeft: '3px solid #722ed1',
                  fontSize: 12,
                  color: '#666',
                }}>
                  <div style={{ fontWeight: 500, marginBottom: 4, color: '#722ed1' }}>
                    🤔 思维链
                  </div>
                  <div style={{ whiteSpace: 'pre-wrap', maxHeight: 200, overflow: 'auto' }}>
                    {msg.thinkingContent}
                  </div>
                </div>
              )}

              {/* 执行轨迹 */}
              {msg.role === 'assistant' && msg.traceEvents && msg.traceEvents.length > 0 && (
                <div style={{ marginBottom: 12 }}>
                  <TracePanel events={msg.traceEvents} maxHeight={200} />
                </div>
              )}

              {/* 消息内容 */}
              <div style={{ whiteSpace: 'pre-wrap', fontSize: 14, lineHeight: 1.7 }}>{msg.content}</div>
              <div style={{ fontSize: 11, marginTop: 6, opacity: 0.6, display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <span>{new Date(msg.timestamp).toLocaleTimeString()}</span>
                {msg.content && (
                  <Tooltip title="复制">
                    <Button type="text" size="small" icon={<CopyOutlined style={{ color: msg.role === 'user' ? '#fff' : undefined, fontSize: 12 }} />}
                      onClick={() => copyMessage(msg.content)} style={{ padding: 0, height: 20, minWidth: 20 }} />
                  </Tooltip>
                )}
              </div>
            </div>
            {msg.role === 'user' && <Avatar icon={<UserOutlined />} style={{ background: '#87d068', flexShrink: 0 }} />}
          </div>
        )) : (
          <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', height: '100%' }}>
            <Empty image={<RobotOutlined style={{ fontSize: 48, color: '#d9d9d9' }} />} description={<span>开始新的对话</span>}>
              <Paragraph type="secondary" style={{ fontSize: 12 }}>基于 Hermes 引擎的本体智能体对话</Paragraph>
              <Paragraph type="secondary" style={{ fontSize: 11 }}>自然语言交互 · 上下文记忆 · 工具调用</Paragraph>
            </Empty>
          </div>
        )}
        {loading && activeSession?.messages[activeSession.messages.length - 1]?.role !== 'assistant' && (
          <div style={{ display: 'flex', gap: 12, marginBottom: 20 }}>
            <Avatar icon={<RobotOutlined />} style={{ background: '#722ed1' }} />
            <div style={{ padding: '12px 16px', borderRadius: 12, background: '#f5f5f5' }}>
              <Space><Spin size="small" /><Text type="secondary">Hermes 正在思考...</Text></Space>
            </div>
          </div>
        )}
        <div ref={messagesEndRef} />
      </div>

      {/* 输入区域 - DeepSeek 风格 */}
      <div style={{
        padding: '16px 24px 24px',
        background: 'linear-gradient(to top, #ffffff 0%, #ffffff 80%, transparent 100%)',
      }}>
        {/* 居中的输入卡片 */}
        <div style={{
          maxWidth: 800,
          margin: '0 auto',
        }}>
          {/* 悬浮功能栏 - 输入框上方 */}
          <div style={{
            display: 'flex',
            alignItems: 'center',
            gap: 8,
            marginBottom: 8,
            padding: '0 4px',
          }}>
            {/* 文件上传按钮 */}
            <Tooltip title="上传文件">
              <Button
                type="text"
                icon={<PaperClipOutlined style={{ fontSize: 18 }} />}
                onClick={() => fileInputRef.current?.click()}
                style={{ color: '#666', padding: '4px 8px' }}
              />
            </Tooltip>
            <input
              ref={fileInputRef}
              type="file"
              multiple
              accept=".txt,.md,.json,.csv,.xml,.html,.css,.js,.ts,.py,.java,.sql,.yaml,.yml,.log,.ini,.conf"
              style={{ display: 'none' }}
              onChange={handleFileUpload}
            />

            {/* 分隔线 */}
            <div style={{ width: 1, height: 16, background: '#e0e0e0' }} />

            {/* 知识库选择器 */}
            {ontologies.length > 0 ? (
              <Select
                mode="multiple"
                value={selectedOntologyIds}
                onChange={setSelectedOntologyIds}
                style={{ minWidth: 120, maxWidth: 200 }}
                placeholder="知识库"
                size="small"
                maxTagCount={1}
                allowClear
                bordered={false}
                suffixIcon={null}
                menuItemSelectedIcon={null}
                popupMatchSelectWidth={200}
              >
                {ontologies.map(o => (
                  <Select.Option key={o.id} value={o.id}>
                    {o.name}
                  </Select.Option>
                ))}
              </Select>
            ) : (
              <Tooltip title='请先实例化本体知识库'>
                <Button type="text" size="small" style={{ color: '#999', padding: '0 8px' }}>
                  <DatabaseOutlined style={{ marginRight: 4 }} />
                  知识库
                </Button>
              </Tooltip>
            )}

            {/* 模型选择器 */}
            {activeProviders.length > 0 ? (
              <Select
                value={selectedModelKey || undefined}
                onChange={setSelectedModelKey}
                style={{ width: 140 }}
                size="small"
                showSearch
                bordered={false}
                optionFilterProp="label"
                placeholder="选择模型"
                suffixIcon={null}
              >
                {activeProviders.flatMap(p =>
                  (p.models || []).map(m => ({
                    value: `${p.id}::${m.modelId}`,
                    label: `${m.name}`,
                  }))
                ).map(opt => (
                  <Select.Option key={opt.value} value={opt.value} label={opt.label}>
                    {opt.label}
                  </Select.Option>
                ))}
              </Select>
            ) : (
              <Tooltip title="请先配置模型">
                <Button type="text" size="small" style={{ color: '#999', padding: '0 8px' }}>
                  <ThunderboltOutlined style={{ marginRight: 4 }} />
                  模型
                </Button>
              </Tooltip>
            )}

            {/* 已上传文件标签 */}
            {uploadedFiles.length > 0 && (
              <>
                <div style={{ width: 1, height: 16, background: '#e0e0e0' }} />
                {uploadedFiles.map(file => (
                  <Tag
                    key={file.id}
                    closable
                    onClose={(e) => { e.preventDefault(); handleRemoveFile(file.id); }}
                    style={{ margin: 0 }}
                  >
                    <FileOutlined style={{ marginRight: 4 }} />
                    {file.name.length > 15 ? file.name.slice(0, 15) + '...' : file.name}
                  </Tag>
                ))}
              </>
            )}

            {/* 任务状态 */}
            {loading && taskStatus !== 'idle' && (
              <>
                <div style={{ width: 1, height: 16, background: '#e0e0e0' }} />
                {taskStatus === 'streaming' && (
                  <Tag color="processing" icon={<Spin size="small" />}>输出中</Tag>
                )}
                {taskStatus === 'cancelling' && (
                  <Tag color="warning">取消中</Tag>
                )}
              </>
            )}
          </div>

          {/* 输入框卡片 */}
          <div style={{
            background: '#fff',
            borderRadius: 16,
            boxShadow: '0 2px 12px rgba(0, 0, 0, 0.08), 0 0 0 1px rgba(0, 0, 0, 0.04)',
            padding: '12px 16px',
            display: 'flex',
            alignItems: 'flex-end',
            gap: 12,
            transition: 'box-shadow 0.2s',
          }}>
            <Input.TextArea
              ref={inputRef}
              value={inputValue}
              onChange={(e) => setInputValue(e.target.value)}
              onKeyDown={handleKeyDown}
              placeholder="输入消息，Enter 发送，Shift+Enter 换行"
              autoSize={{ minRows: 1, maxRows: 6 }}
              bordered={false}
              style={{
                flex: 1,
                fontSize: 15,
                lineHeight: 1.6,
                resize: 'none',
                padding: '4px 0',
              }}
              disabled={loading}
            />
            {loading ? (
              <Button
                type="text"
                danger
                icon={<StopOutlined style={{ fontSize: 18 }} />}
                onClick={handleCancelTask}
                loading={taskStatus === 'cancelling'}
                style={{
                  width: 36,
                  height: 36,
                  borderRadius: 8,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                }}
              />
            ) : (
              <Button
                type="primary"
                icon={<SendOutlined style={{ fontSize: 16 }} />}
                onClick={handleSend}
                disabled={!inputValue.trim()}
                style={{
                  width: 36,
                  height: 36,
                  borderRadius: 8,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  background: inputValue.trim() ? '#1677ff' : '#d9d9d9',
                  borderColor: inputValue.trim() ? '#1677ff' : '#d9d9d9',
                }}
              />
            )}
          </div>

          {/* 底部提示 */}
          <div style={{
            textAlign: 'center',
            marginTop: 8,
            color: '#999',
            fontSize: 11
          }}>
            本体智能体基于 Hermes 引擎，支持自然语言交互、上下文记忆与工具调用
          </div>
        </div>
      </div>
    </>
  );

  // 渲染日程面板内容
  const renderScheduleContent = () => {
    const scheduleColumns = [
      {
        title: '任务名称',
        dataIndex: 'name',
        key: 'name',
        width: 180,
        render: (name: string, record: ScheduleTask) => (
          <Space>
            {record.status === 'running' && <Badge status="processing" />}
            {record.status === 'active' && <Badge status="success" />}
            {record.status === 'paused' && <Badge status="warning" />}
            <Text>{name}</Text>
          </Space>
        ),
      },
      {
        title: '执行次数',
        dataIndex: 'executionCount',
        key: 'executionCount',
        width: 80,
        render: (count: string) => <Tag color={count === 'single' ? 'orange' : 'blue'}>{count === 'single' ? '单次' : '多次'}</Tag>,
      },
      {
        title: '执行规则',
        key: 'rule',
        width: 180,
        render: (_: any, record: ScheduleTask) => (
          <Space direction="vertical" size={0}>
            <Text type="secondary" style={{ fontSize: 12 }}>{generateRuleDescription(record)}</Text>
            <Text style={{ fontSize: 12 }}>执行时间: {record.executionTime}</Text>
          </Space>
        ),
      },
      {
        title: '下次运行',
        dataIndex: 'nextRun',
        key: 'nextRun',
        width: 140,
        render: (nextRun: string) => dayjs(nextRun).format('MM-DD HH:mm'),
      },
      {
        title: '状态',
        dataIndex: 'status',
        key: 'status',
        width: 80,
        render: (status: string) => {
          const config: Record<string, { color: string; text: string }> = {
            active: { color: 'success', text: '已启动' },
            paused: { color: 'warning', text: '已暂停' },
            running: { color: 'processing', text: '运行中' },
            completed: { color: 'default', text: '已完成' },
          };
          const c = config[status] || { color: 'default', text: status };
          return <Tag color={c.color}>{c.text}</Tag>;
        },
      },
      {
        title: '操作',
        key: 'action',
        width: 150,
        render: (_: any, record: ScheduleTask) => (
          <Space size="small">
            <Button type="link" size="small" icon={<EditOutlined />} onClick={() => handleEditSchedule(record)}>编辑</Button>
            <Popconfirm title="确定删除此任务吗？" onConfirm={() => handleDeleteTask(record.id)} okText="确定" cancelText="取消">
              <Button type="link" size="small" danger icon={<DeleteOutlined />}>删除</Button>
            </Popconfirm>
            <Button type="link" size="small" icon={<PlayCircleOutlined />} onClick={() => handleExecuteNow(record)}>执行</Button>
          </Space>
        ),
      },
    ];

    return (
      <div style={{ padding: 24, height: '100%', display: 'flex', flexDirection: 'column' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 24 }}>
          <Space>
            <Button type="text" icon={<ArrowLeftOutlined />} onClick={handleBackToChat} />
            <Title level={4} style={{ margin: 0 }}>我的日程</Title>
          </Space>
          <Button type="primary" icon={<PlusOutlined />} onClick={handleCreateSchedule}>新建日程</Button>
        </div>
        <div style={{ flex: 1, overflow: 'auto' }}>
          <Table
            dataSource={scheduleTasks}
            columns={scheduleColumns}
            rowKey="id"
            pagination={{ pageSize: 10, showSizeChanger: true, showTotal: (total) => `共 ${total} 条` }}
            locale={{ emptyText: <Empty description="暂无日程任务" image={Empty.PRESENTED_IMAGE_SIMPLE} /> }}
          />
        </div>
      </div>
    );
  };

  // 渲染技能面板内容
  const renderSkillContent = () => {
    const skills = skillTab === 'my' ? mySkills : skillTab === 'hermes' ? hermesSkills : SKILL_MARKET;
    const filteredSkills = getFilteredSkills(skills);

    return (
      <div style={{ padding: 24, height: '100%', display: 'flex', flexDirection: 'column' }}>
        {/* 标题区域 */}
        <div style={{ display: 'flex', alignItems: 'center', marginBottom: 16 }}>
          <Button type="text" icon={<ArrowLeftOutlined />} onClick={handleBackToChat} />
          <Title level={4} style={{ margin: 0 }}>技能中心</Title>
        </div>

        {/* Tab 切换 */}
        <div style={{ marginBottom: 16 }}>
          <Segmented
            value={skillTab}
            onChange={(v) => setSkillTab(v as 'my' | 'market' | 'hermes')}
            options={[
              { value: 'my', label: <Space><BookOutlined />我的技能</Space> },
              { value: 'hermes', label: <Space><ThunderboltOutlined />Hermes技能</Space> },
              { value: 'market', label: <Space><ShopOutlined />技能市场</Space> },
            ]}
            block
          />
        </div>

        {/* 搜索框 */}
        <Input
          placeholder="搜索技能..."
          prefix={<SearchOutlined />}
          value={skillSearchValue}
          onChange={(e) => setSkillSearchValue(e.target.value)}
          allowClear
          style={{ marginBottom: 16 }}
        />

        {/* 筛选标签 */}
        <div style={{ marginBottom: 16, display: 'flex', flexWrap: 'wrap', gap: 8 }}>
          {SKILL_TAGS.map(tag => (
            <Tag
              key={tag}
              color={skillFilter === tag ? 'blue' : 'default'}
              style={{ cursor: 'pointer', padding: '2px 8px' }}
              onClick={() => setSkillFilter(tag)}
            >
              {tag}
            </Tag>
          ))}
        </div>

        {/* 技能卡片列表 */}
        <div style={{ flex: 1, overflow: 'auto' }}>
          {filteredSkills.length > 0 ? (
            <Row gutter={[16, 16]}>
              {filteredSkills.map(skill => (
                <Col key={skill.id} xs={24} sm={12} md={12} lg={8}>
                  <Card
                    size="small"
                    hoverable
                    style={{ height: '100%' }}
                    styles={{ body: { padding: 16 } }}
                  >
                    <Space direction="vertical" style={{ width: '100%' }}>
                      <Tag color={getTagColor(skill.tag)}>{skill.tag}</Tag>
                      <Text strong style={{ fontSize: 15 }}>{skill.name}</Text>
                      <Paragraph type="secondary" style={{ fontSize: 12, marginBottom: 12, minHeight: 40 }}>
                        {skill.description}
                      </Paragraph>
                      <Space style={{ width: '100%' }}>
                        {skillTab === 'my' ? (
                          <>
                            <Button
                              type="primary"
                              icon={<ThunderboltOutlined />}
                              onClick={() => handleUseSkill(skill)}
                              style={{ flex: 1 }}
                            >
                              使用
                            </Button>
                            <Popconfirm title="确定移除此技能吗？" onConfirm={() => handleRemoveMySkill(skill.id)} okText="确定" cancelText="取消">
                              <Button danger icon={<DeleteOutlined />} />
                            </Popconfirm>
                          </>
                        ) : (
                          <Button
                            type={mySkills.find(s => s.id === skill.id) ? 'default' : 'primary'}
                            icon={<PlusOutlined />}
                            onClick={() => handleAddSkill(skill)}
                            style={{ width: '100%' }}
                            disabled={!!mySkills.find(s => s.id === skill.id)}
                          >
                            {mySkills.find(s => s.id === skill.id) ? '已添加' : '添加'}
                          </Button>
                        )}
                      </Space>
                    </Space>
                  </Card>
                </Col>
              ))}
            </Row>
          ) : (
            <Empty
              description={skillTab === 'my' ? '暂无我的技能，请从技能市场添加' : '没有找到匹配的技能'}
              image={Empty.PRESENTED_IMAGE_SIMPLE}
              style={{ marginTop: 60 }}
            />
          )}
        </div>
      </div>
    );
  };

  return (
    <div style={{ display: 'flex', gap: 16, height: 'calc(100vh - 140px)' }}>
      {/* 左侧面板 */}
      <Card style={{ width: 280, flexShrink: 0, display: 'flex', flexDirection: 'column' }}
        styles={{ body: { padding: 0, flex: 1, display: 'flex', flexDirection: 'column', overflow: 'hidden' } }}>
        <div style={{ padding: '12px 16px', borderBottom: '1px solid #f0f0f0' }}>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 8 }}>
            <Space>
              <Avatar icon={<UserOutlined />} size="small" style={{ background: '#1677ff' }} />
              <Text strong>{username}</Text>
            </Space>
            <Button type="primary" size="small" icon={<PlusOutlined />} onClick={() => { setRightPanelMode('chat'); createSession(); }}>新建对话</Button>
          </div>
          <div style={{ display: 'flex', gap: 8 }}>
            <Button size="small" icon={<StarOutlined />} onClick={() => setFeatureModalOpen(true)} style={{ flex: 1 }}>特性</Button>
            <Button size="small" icon={<ToolOutlined />} onClick={handleOpenSkill} style={{ flex: 1 }} type={rightPanelMode === 'skill' ? 'primary' : 'default'}>技能</Button>
            <Button size="small" icon={<CalendarOutlined />} onClick={handleOpenSchedule} style={{ flex: 1 }} type={rightPanelMode === 'schedule' ? 'primary' : 'default'}>日程</Button>
          </div>
        </div>

        <Divider style={{ margin: 0 }} />

        <div style={{ padding: '12px 16px', display: 'flex', alignItems: 'center', gap: 8, background: '#fafafa' }}>
          <HistoryOutlined style={{ color: '#666' }} />
          <Text strong style={{ fontSize: 14 }}>对话历史</Text>
        </div>

        <div style={{ flex: 1, overflow: 'auto', padding: '8px 0' }}>
          {sessions.length > 0 ? sessions.map(session => (
            <div key={session.id} onClick={() => { setActiveSessionId(session.id); setRightPanelMode('chat'); }}
              style={{ padding: '10px 16px', cursor: 'pointer', background: activeSessionId === session.id ? '#e6f4ff' : 'transparent', borderRight: activeSessionId === session.id ? '3px solid #1677ff' : '3px solid transparent', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <div style={{ flex: 1, minWidth: 0 }}>
                <Text ellipsis style={{ fontSize: 13, fontWeight: activeSessionId === session.id ? 600 : 400 }}>{session.title}</Text>
                <div style={{ marginTop: 2 }}><Text type="secondary" style={{ fontSize: 11 }}>{session.messages.length} 条消息</Text></div>
              </div>
              <Tooltip title="删除">
                <Button type="text" size="small" danger icon={<DeleteOutlined />} onClick={(e) => { e.stopPropagation(); deleteSession(session.id); }} />
              </Tooltip>
            </div>
          )) : <Empty description="暂无对话" image={Empty.PRESENTED_IMAGE_SIMPLE} style={{ marginTop: 40 }} />}
        </div>
      </Card>

      {/* 右侧面板 */}
      <Card style={{ flex: 1, display: 'flex', flexDirection: 'column', overflow: 'hidden' }}
        styles={{ body: { padding: 0, flex: 1, display: 'flex', flexDirection: 'column', overflow: 'hidden' } }}
        title={rightPanelMode === 'chat' ? (
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', width: '100%' }}>
            <Space>
              <RobotOutlined style={{ color: '#1677ff' }} />
              <span>本体智能体</span>
              {hermesStatus?.available && <Tag icon={<CheckCircleOutlined />} color="success" style={{ fontSize: 11 }}>Hermes 已就绪</Tag>}
              {!hermesStatus?.available && <Tooltip title={hermesStatus?.error || '请检查模型配置'}><Tag icon={<CloseCircleOutlined />} color="error" style={{ fontSize: 11, cursor: 'help' }}>服务不可用</Tag></Tooltip>}
            </Space>
            <Tooltip title="清空对话">
              <Button type="text" size="small" icon={<ClearOutlined />} onClick={clearMessages} disabled={!activeSession?.messages.length} />
            </Tooltip>
          </div>
        ) : null}
      >
        {rightPanelMode === 'chat' && renderChatContent()}
        {rightPanelMode === 'schedule' && renderScheduleContent()}
        {rightPanelMode === 'skill' && renderSkillContent()}
      </Card>

      {/* 特性模态框 */}
      <Modal title={<Space><StarOutlined />特性管理</Space>} open={featureModalOpen} onCancel={() => setFeatureModalOpen(false)} footer={null} width={600}>
        <Paragraph type="secondary">利用 Hermes 的自学习能力，通过对话积累知识和经验。</Paragraph>
        <Divider />
        <div style={{ padding: 16, background: '#f5f5f5', borderRadius: 8 }}><Text>特性功能开发中，敬请期待...</Text></div>
      </Modal>

      {/* 新建/编辑日程模态框 */}
      <Modal
        title={<Space><CalendarOutlined />{editingTask ? '编辑日程' : '新建日程'}</Space>}
        open={scheduleModalOpen}
        onCancel={() => setScheduleModalOpen(false)}
        onOk={handleSaveSchedule}
        okText="保存"
        cancelText="取消"
        width={550}
      >
        <Form form={scheduleForm} layout="vertical" style={{ marginTop: 16 }}>
          <Form.Item name="name" label="任务名称" rules={[{ required: true, message: '请输入任务名称' }]}>
            <Input placeholder="请输入任务名称，如：每日数据同步" />
          </Form.Item>

          <Form.Item name="command" label="任务详情" extra="示例：每天早上9点自动从数据源同步最新的产品数据，并更新本体知识库中的产品实体和关系。">
            <Input.TextArea rows={4} placeholder="请描述任务的具体内容和目标，如：同步数据、更新本体、生成报告等..." />
          </Form.Item>

          <Form.Item name="executionCount" label="执行次数" rules={[{ required: true }]} initialValue="multiple">
            <Select options={[
              { value: 'multiple', label: '多次' },
              { value: 'single', label: '单次' },
            ]} />
          </Form.Item>

          {executionCount === 'multiple' && (
            <>
              <Form.Item name="frequency" label="执行规则" rules={[{ required: true }]} initialValue="daily">
                <Select options={[
                  { value: 'hourly', label: '每小时' },
                  { value: 'daily', label: '每天' },
                  { value: 'weekly', label: '每周' },
                  { value: 'monthly', label: '每月' },
                ]} />
              </Form.Item>

              {frequency === 'hourly' && (
                <Form.Item label="执行规则" required>
                  <Space>
                    <Text>每隔</Text>
                    <Form.Item name="hourInterval" noStyle rules={[{ required: true, message: '请输入小时数' }]}>
                      <InputNumber min={1} max={24} style={{ width: 80 }} placeholder="1" />
                    </Form.Item>
                    <Text>小时执行一次</Text>
                  </Space>
                </Form.Item>
              )}

              {frequency === 'daily' && (
                <Form.Item label="执行规则">
                  <Text type="secondary">每天执行一次</Text>
                </Form.Item>
              )}

              {frequency === 'weekly' && (
                <Form.Item label="执行规则" required>
                  <Space>
                    <Text>每</Text>
                    <Form.Item name="weeklyDay" noStyle rules={[{ required: true, message: '请选择星期几' }]}>
                      <Select style={{ width: 100 }} options={WEEKDAY_OPTIONS} placeholder="选择" />
                    </Form.Item>
                    <Text>执行一次</Text>
                  </Space>
                </Form.Item>
              )}

              {frequency === 'monthly' && (
                <Form.Item label="执行规则" required>
                  <Space>
                    <Text>每月</Text>
                    <Form.Item name="monthlyDay" noStyle rules={[{ required: true, message: '请选择日期' }]}>
                      <Select style={{ width: 100 }} options={MONTHLY_DAY_OPTIONS} placeholder="选择" />
                    </Form.Item>
                    <Text>执行一次</Text>
                  </Space>
                </Form.Item>
              )}

              <Form.Item name="executionTime" label="执行时间" rules={[{ required: true, message: '请选择执行时间' }]}>
                <TimePicker format="HH:mm" style={{ width: '100%' }} placeholder="选择执行时间" />
              </Form.Item>
            </>
          )}

          {executionCount === 'single' && (
            <Form.Item name="executionTime" label="执行时间" rules={[{ required: true, message: '请选择执行时间' }]}>
              <TimePicker format="HH:mm" style={{ width: '100%' }} placeholder="选择执行时间" />
            </Form.Item>
          )}
        </Form>
      </Modal>
    </div>
  );
}
