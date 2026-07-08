import { useState, useEffect, useCallback, useRef } from 'react';
import {
  Typography,
  Button,
  Space,
  Modal,
  message,
  Card,
  Tag,
  Select,
  TreeSelect,
  Input,
  Empty,
  Tooltip,
  Alert,
  Spin,
  Popconfirm,
  Descriptions,
  Tabs,
  Steps,
  Divider,
  Table,
  Form,
  Row,
  Col,
  Upload,
  Collapse,
  Statistic,
  List,
  Checkbox,
  Segmented,
  Slider,
} from 'antd';
import {
  ApartmentOutlined,
  ThunderboltOutlined,
  CopyOutlined,
  DeleteOutlined,
  CodeOutlined,
  EditOutlined,
  FileTextOutlined,
  RightOutlined,
  HistoryOutlined,
  ExportOutlined,
  UnorderedListOutlined,
  PauseCircleOutlined,
  RedoOutlined,
  SaveOutlined,
  CheckCircleOutlined,
  CloseCircleOutlined,
  WarningOutlined,
  SafetyCertificateOutlined,
  ApiOutlined,
  DownloadOutlined,
  NodeIndexOutlined,
  LinkOutlined,
  PlusOutlined,
  MinusOutlined,
  UploadOutlined,
  ExperimentOutlined,
  TableOutlined,
  ArrowRightOutlined,
  ToolOutlined,
  DatabaseOutlined,
  UserOutlined,
} from '@ant-design/icons';
import type { OntologyExtractionResult, ModelProvider } from '@/types';
import { getProviderList } from '@/api/model';
import { listAllCompletedFiles, uploadFile } from '@/api/fileUpload';
import type { FileUploadRecord } from '@/api/fileUpload';
import {
  importFromMarkdownStream,
  getTtlContent,
  updateTtlContent,
  exportOntology,
  regenerateTtl,
  deleteOntology,
  getAllOntologyVersions,
  saveOntologyVersion,
  importTtlFile,
  getObjectTypes,
  getLinkTypes,
  createObjectType,
  updateObjectType,
  deleteObjectType,
  createLinkType,
  updateLinkType,
  deleteLinkType,
  updateObjectPosition,
  validateOntology,
  autoFixOntology,
  hermitReason,
  pelletReason,
  instantiateOntology,
  executeSparqlQuery,
  getRulesByOntology,
  createRule,
  updateRule,
  deleteRule,
  activateRule,
  deactivateRule,
} from '@/api/ontology';

const { Title, Text } = Typography;

interface OntologyVersion {
  id: string;
  version: string;
  versionName: string;
  name: string;
  description: string;
  status: string;
  classCount: number;
  propertyCount: number;
  ttlPath: string | null;
  instantiated: boolean;
  createdAt: string;
  updatedAt: string;
  current: boolean;
}

const NODE_COLORS = [
  '#1677ff', '#722ed1', '#13c2c2', '#eb2f96', '#fa8c16',
  '#52c41a', '#2f54eb', '#faad14', '#f5222d', '#1d39c4',
  '#9254de', '#36cfc9', '#ff85c0', '#ffc53d', '#73d13d',
];

const VERSION_NAME_PATTERN = /^[\u4e00-\u9fa5a-zA-Z0-9_ \-]{1,50}$/;

const DEFAULT_SYSTEM_PROMPT = `请基于输入的 Markdown 文件内容，严格按照 **W3C OWL2 规范** 提取并构建本体模型。

## 一、输入说明
- 输入文件格式：Markdown（.md）
- 内容预期包含：本体术语定义、层次结构、属性说明、实例数据、规则描述等结构化或半结构化信息。

## 二、本体建模强制规范
### 1. 类 (Classes)
- 必须为每个识别出的类定义对应的数据属性（Data Property）。
- 数据属性应绑定至该类作为定义域（\`rdfs:domain\`），即使值为空。
- 类与类之间的父子关系（子类关系）需使用 \`rdfs:subClassOf\` 明确声明。

### 2. 个体 (Individuals)
- **强制检查与生成**：若输入内容包含任何类的**个体实例化描述**（如示例数据、具体记录、实例列表），必须为该类创建对应的个体（Named Individuals）。
- 个体声明格式：\`<个体IRI> rdf:type <类IRI> .\`
- 个体必须填充在输入中已明确的数据属性值。
- **⚠️ IRI命名强制规范（违反将导致Protégé无法识别个体）**：个体IRI的本地名（冒号后面的部分）**绝对不允许使用中文、空格、特殊字符**，只能使用英文字母、数字、下划线和短横线。中文含义通过 \`rdfs:label\` 表达。
  - ✅ 正确：\`:InwardRemittance a owl:NamedIndividual , :SettlementProduct ; rdfs:label "汇入汇款"\`
  - ❌ 错误：\`:汇入汇款 a owl:NamedIndividual , :SettlementProduct\` — 中文IRI会导致Protégé/OWL API无法识别个体

### 3. 属性 (Properties)
- **对象属性 (Object Properties)**：用于关联个体与个体，需定义定义域（\`rdfs:domain\`）和值域（\`rdfs:range\`）。
- **数据属性 (Data Properties)**：用于关联个体与字面量（Literal），需指定 XML Schema 数据类型（如 \`xsd:string\`、\`xsd:integer\`）。

### 4. 约束 (Constraints / Axioms)
- 识别并转译输入中隐含的 OWL2 约束，包括但不限于：
  - 基数限制（\`owl:cardinality\`）
  - 全称/存在量化（\`owl:allValuesFrom\`、\`owl:someValuesFrom\`）
  - 属性特征（如 \`owl:FunctionalProperty\`）

### 5. SWRL 规则（⚠️ 极其重要，违反将导致规则无法加载）
- 若输入包含推理规则描述，必须生成对应的 **SWRL 规则**。
- **规则数量完整性**：必须逐一扫描文档中每个业务场景/决策逻辑，为每个场景单独生成一条 SWRL 规则。不同场景的条件或结论不同即为不同规则，严禁合并或遗漏。文档中有N个独立业务场景，就必须生成至少N条SWRL规则。
- 规则中引用的**类前缀**和**属性前缀**必须与本体定义部分保持一致。
- 规则体与规则头中的原子必须完整引用对应的 \`类\` 或 \`数据属性/对象属性\`。
- **SWRL 语法规范（强制）**：必须使用纯 Turtle 集合语法 \`( )\` 编写 swrl:body 和 swrl:head，每个原子用 \`[ ]\` 空白节点包裹。
  - ✅ 正确写法：\`swrl:body ( [ a swrl:ClassAtom ; swrl:classPredicate :X ; swrl:argument1 :x ] [ a swrl:DatavaluedPropertyAtom ; swrl:propertyPredicate :hasY ; swrl:argument1 :x ; swrl:argument2 "值" ] ) ;\`
  - ❌ 错误写法：\`swrl:body ( a swrl:AtomList ; rdf:first [...] ; rdf:rest (...) )\` — 在集合括号内使用 rdf:first/rdf:rest 会导致 Jena 解析失败
- **SWRL BuiltinAtom 规范（强制）**：若需使用内置函数（如字符串匹配），必须遵守：
  - swrl:builtin 指向内置函数（如 swrlb:containsIgnoreCase）
  - swrl:arguments **必须使用 RDF 集合格式 \`( )\`** 包裹参数列表
  - ✅ 正确：\`[ a swrl:BuiltinAtom ; swrl:builtin swrlb:containsIgnoreCase ; swrl:arguments ( :stage "关键词" ) ]\`
  - ❌ 错误：\`[ a swrl:BuiltinAtom ; swrl:builtin swrlb:containsIgnoreCase ; swrl:arguments :stage "关键词" ]\` — 缺少集合括号会导致解析失败
- **SWRL 变量规范**：swrl:argument1 和 swrl:argument2 的值类型必须与原子类型匹配：
  - ClassAtom: argument1 = 变量（如 :x），用 DatavaluedPropertyAtom 绑定属性值
  - DatavaluedPropertyAtom: argument2 = 字面量值（如 "出口商"），不能是变量
  - 若需比较属性值与关键词，先用 DatavaluedPropertyAtom 将属性值绑定到变量，再用 BuiltinAtom 比较变量
- 每条规则必须同时有 swrl:body 和 swrl:head，且两者都不能为空集合。
- 规则命名使用 Rule1, Rule2, Rule3... 依次编号。
- **⚠️ SWRL变量声明（强制）**：规则中使用的所有变量（如 :c, :s, :t, :p 等 swrl:argument1/argument2 引用的变量）必须声明为 \`swrl:Variable\`，否则推理器会拒绝整个本体。
  - ✅ 正确：在规则之前添加 \`:c a swrl:Variable . :s a swrl:Variable . :t a swrl:Variable . :p a swrl:Variable .\`
  - ❌ 错误：规则中引用变量但从未声明

## 三、执行检查清单（请逐项确认）
- 是否所有类都完全输出了所有数据属性？
- 是否检查了输入内容中的个体实例并全部生成为 OWL Individual？
- 是否使用了标准 Turtle 语法与 OWL2 保留词汇？
- SWRL所有规则是否都没有遗漏全部输出了？请务必仔细、反复检查，确保场景全覆盖，遗漏场景将直接导致业务决策逻辑缺失。
- SWRL规则是否使用了纯集合语法（没有在括号内使用 a swrl:AtomList / rdf:first / rdf:rest）？
- SWRL BuiltinAtom 的 swrl:arguments 是否使用了集合格式 ( )？
- SWRL规则中使用的变量是否都声明为 swrl:Variable？
- 个体（NamedIndividual）声明是否完整（同时声明了 owl:NamedIndividual 和所属类）？
- 所有个体的IRI本地名是否只使用了英文字母、数字、下划线和短横线（不含中文和空格）？`;

const OntologyPage: React.FC = () => {
  // 模型选择
  const [activeProviders, setActiveProviders] = useState<ModelProvider[]>([]);
  const [selectedModelKey, setSelectedModelKey] = useState<string>('');

  // 提取对话框
  const [extractModalVisible, setExtractModalVisible] = useState(false);
  const [extractPhase, setExtractPhase] = useState<'config' | 'extracting' | 'paused' | 'done'>('config');
  const [mdFileList, setMdFileList] = useState<FileUploadRecord[]>([]);
  const [mdFileLoading, setMdFileLoading] = useState(false);
  const [selectedFileId, setSelectedFileId] = useState<string>('');
  const [systemPrompt, setSystemPrompt] = useState<string>(DEFAULT_SYSTEM_PROMPT);
  const [showPromptEditor, setShowPromptEditor] = useState<boolean>(false);

  // 将 mdFileList 按 tenantId 分组构建 TreeSelect 树形数据
  const buildMdFileTreeData = useCallback((files: FileUploadRecord[]) => {
    const folderMap = new Map<string, { title: string; value: string; key: string; selectable: boolean; children: any[] }>();
    const rootFiles: any[] = [];

    files.forEach(f => {
      const folderKey = f.tenantId && f.tenantId !== 'default' ? f.tenantId : 'default';
      const folderLabel = f.tenantId && f.tenantId !== 'default' ? f.tenantId : '根目录';
      if (!folderMap.has(folderKey)) {
        folderMap.set(folderKey, {
          title: folderLabel,
          value: `__folder_${folderKey}`,
          key: `__folder_${folderKey}`,
          selectable: false,
          children: [],
        });
      }
      folderMap.get(folderKey)!.children.push({
        title: `${f.originalFilename} (${(f.fileSize / 1024).toFixed(1)} KB)`,
        value: f.id,
        key: f.id,
      });
    });

    if (folderMap.size === 1 && folderMap.has('default')) {
      return folderMap.get('default')!.children;
    }

    folderMap.forEach(node => rootFiles.push(node));
    rootFiles.sort((a, b) => (a.key === '__folder_default' ? -1 : b.key === '__folder_default' ? 1 : 0));
    return rootFiles;
  }, []);

  // 流式输出
  const [streamContent, setStreamContent] = useState('');
  const streamEndRef = useRef<HTMLDivElement>(null);
  const abortControllerRef = useRef<AbortController | null>(null);

  // 提取结果
  const [extractionResult, setExtractionResult] = useState<OntologyExtractionResult | null>(null);

  // TTL文件导入对话框
  const [importTtlModalVisible, setImportTtlModalVisible] = useState(false);
  const [importTtlName, setImportTtlName] = useState('');
  const [importTtlVersionName, setImportTtlVersionName] = useState('');
  const [ttlUploadFile, setTtlUploadFile] = useState<File | null>(null);
  const [importTtlLoading, setImportTtlLoading] = useState(false);

  // 保存：本体名称 & 版本名称
  const [ontologyName, setOntologyName] = useState('');
  const [versionName, setVersionName] = useState('');
  const [saving, setSaving] = useState(false);

  // 所有本体版本列表
  const [allVersions, setAllVersions] = useState<OntologyVersion[]>([]);
  const [allVersionsLoading, setAllVersionsLoading] = useState(false);
  const [selectedVersionId, setSelectedVersionId] = useState<string>('');

  // TTL 查看
  const [ttlContent, setTtlContent] = useState('');
  const [ttlVisible, setTtlVisible] = useState(false);
  const [ttlLoading, setTtlLoading] = useState(false);

  // TTL 在线编辑
  const [editTtlVisible, setEditTtlVisible] = useState(false);
  const [editTtlContent, setEditTtlContent] = useState('');
  const [editTtlId, setEditTtlId] = useState('');
  const [editTtlLoading, setEditTtlLoading] = useState(false);
  const [editTtlSaving, setEditTtlSaving] = useState(false);

  // 图可视化
  const graphContainerRef = useRef<HTMLDivElement>(null);
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const graphRef = useRef<any>(null);
  const [browseClasses, setBrowseClasses] = useState<any[]>([]);
  const [browseProperties, setBrowseProperties] = useState<any[]>([]);
  const [graphLoading, setGraphLoading] = useState(false);
  const [browseViewMode, setBrowseViewMode] = useState<'graph' | 'mindmap'>('graph');

  // TTL 校验 & 推理验证
  const [validateModalVisible, setValidateModalVisible] = useState(false);
  const [validateTarget, setValidateTarget] = useState<{ id: string; name: string; version: string } | null>(null);
  const [validateActiveTab, setValidateActiveTab] = useState<string>('validate');
  const [validateLoading, setValidateLoading] = useState(false);
  const [validateResult, setValidateResult] = useState<any>(null);
  const [autoFixModalVisible, setAutoFixModalVisible] = useState(false);
  const [autoFixLoading, setAutoFixLoading] = useState(false);
  const [selectedFixIndices, setSelectedFixIndices] = useState<number[]>([]);
  const [selectedWarningIndices, setSelectedWarningIndices] = useState<number[]>([]);
  const [hermitResult, setHermitResult] = useState<any>(null);
  const [hermitLoading, setHermitLoading] = useState(false);
  const [pelletResult, setPelletResult] = useState<any>(null);
  const [pelletLoading, setPelletLoading] = useState(false);
  const [instantiateResult, setInstantiateResult] = useState<{ success: boolean; message: string } | null>(null);
  const [sparqlQuery, setSparqlQuery] = useState('');
  const [sparqlResult, setSparqlResult] = useState<any>(null);
  const [sparqlLoading, setSparqlLoading] = useState(false);

  // Protégé 可视化精修
  const protegeGraphRef = useRef<HTMLDivElement>(null);
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const protegeGraphInstRef = useRef<any>(null);
  const [protegeClasses, setProtegeClasses] = useState<any[]>([]);
  const [protegeProperties, setProtegeProperties] = useState<any[]>([]);
  const [protegeLoading, setProtegeLoading] = useState(false);
  const [selectedNode, setSelectedNode] = useState<any>(null);
  const [selectedEdge, setSelectedEdge] = useState<any>(null);
  const [protegeViewMode, setProtegeViewMode] = useState<'graph' | 'mindmap'>('graph');
  const [graphZoom, setGraphZoom] = useState(1); // 画布缩放比例
  const [protegeActiveTab, setProtegeActiveTab] = useState<string>('graph');
  const [editClassModalVisible, setEditClassModalVisible] = useState(false);
  const [editLinkModalVisible, setEditLinkModalVisible] = useState(false);
  const [addClassModalVisible, setAddClassModalVisible] = useState(false);
  // 拖拽创建关系 Modal
  const [createEdgeModalVisible, setCreateEdgeModalVisible] = useState(false);
  const [edgeDraft, setEdgeDraft] = useState<{ sourceId: string; targetId: string } | null>(null);
  const [createEdgeForm] = Form.useForm();
  const [createEdgeSubmitting, setCreateEdgeSubmitting] = useState(false);
  // 双击编辑关系 Modal
  const [dblclickEditEdgeModalVisible, setDblclickEditEdgeModalVisible] = useState(false);
  const [dblclickSelectedEdge, setDblclickSelectedEdge] = useState<any>(null);
  const [dblclickEditEdgeForm] = Form.useForm();
  const [dblclickEditEdgeSubmitting, setDblclickEditEdgeSubmitting] = useState(false);
  const [addLinkModalVisible, setAddLinkModalVisible] = useState(false);
  const [editClassSaving, setEditClassSaving] = useState(false);
  const [editLinkSaving, setEditLinkSaving] = useState(false);
  const [protegeSaving, setProtegeSaving] = useState(false);
  // 业务规则管理
  const [protegeRules, setProtegeRules] = useState<any[]>([]);
  const [protegeIndividuals, setProtegeIndividuals] = useState<any[]>([]);
  const [rulesLoading, setRulesLoading] = useState(false);
  const [addRuleModalVisible, setAddRuleModalVisible] = useState(false);
  const [editRuleModalVisible, setEditRuleModalVisible] = useState(false);
  const [selectedRule, setSelectedRule] = useState<any>(null);
  const [ruleSaving, setRuleSaving] = useState(false);
  const [ruleForm] = Form.useForm();
  const [form] = Form.useForm();
  const [linkForm] = Form.useForm();
  const [dataPropForm] = Form.useForm();
  const [addDataPropModalVisible, setAddDataPropModalVisible] = useState(false);
  const [dataPropSaving, setDataPropSaving] = useState(false);
  // 继承类(subClassOf)管理
  const [subClassForm] = Form.useForm();
  const [addSubClassModalVisible, setAddSubClassModalVisible] = useState(false);
  const [subClassSaving, setSubClassSaving] = useState(false);
  // 右键菜单 - 添加关系连线
  const [contextMenuNode, setContextMenuNode] = useState<any>(null);
  const [contextMenuPosition, setContextMenuPosition] = useState<{ x: number; y: number } | null>(null);
  const [contextMenuVisible, setContextMenuVisible] = useState(false);
  const [edgeCreating, setEdgeCreating] = useState(false); // 是否正在创建连线状态

  // 使用 ref 存储这些状态，避免触发 renderProtegeGraph 重新渲染
  const edgeCreatingRef = useRef(false);
  const contextMenuNodeRef = useRef<any>(null);

  // 同步 state 和 ref
  useEffect(() => {
    edgeCreatingRef.current = edgeCreating;
  }, [edgeCreating]);

  useEffect(() => {
    contextMenuNodeRef.current = contextMenuNode;
  }, [contextMenuNode]);

  const loadActiveProviders = useCallback(async () => {
    try {
      const allProviders = await getProviderList();
      const active = (allProviders || []).filter(p => p.status?.toUpperCase() === 'ACTIVE');
      setActiveProviders(active);
      if (active.length > 0 && !selectedModelKey) {
        const firstWithModels = active.find(p => p.models?.length > 0);
        if (firstWithModels?.models?.[0]) {
          setSelectedModelKey(`${firstWithModels.id}::${firstWithModels.models[0].modelId}`);
        }
      }
    } catch { /* silent */ }
  }, [selectedModelKey]);

  useEffect(() => { loadActiveProviders(); }, [loadActiveProviders]);

  // 页面加载时获取所有本体版本
  const loadAllVersions = useCallback(async () => {
    setAllVersionsLoading(true);
    try {
      const data = await getAllOntologyVersions();
      setAllVersions(data || []);
    } catch {
      setAllVersions([]);
    } finally {
      setAllVersionsLoading(false);
    }
  }, []);

  useEffect(() => { loadAllVersions(); }, [loadAllVersions]);

  // 清理 G6 graph
  useEffect(() => {
    return () => {
      if (graphRef.current) {
        graphRef.current.destroy();
        graphRef.current = null;
      }
    };
  }, []);

  // 自动滚动到底部
  useEffect(() => {
    if (streamEndRef.current) {
      streamEndRef.current.scrollIntoView({ behavior: 'instant' });
    }
  }, [streamContent]);

  // ===== Markdown自动提取本体模型 =====
  const handleOpenExtractModal = async () => {
    setExtractModalVisible(true);
    setExtractPhase('config');
    setStreamContent('');
    setExtractionResult(null);
    setSelectedFileId('');
    setSystemPrompt(DEFAULT_SYSTEM_PROMPT);
    setShowPromptEditor(false);
    setOntologyName('');
    setVersionName('');
    // 加载已上传的 Markdown 文件列表（跨所有文件夹）
    setMdFileLoading(true);
    try {
      const files = await listAllCompletedFiles();
      const mdFiles = (files || []).filter(
        f => f.originalFilename?.toLowerCase().endsWith('.md') || f.originalFilename?.toLowerCase().endsWith('.markdown'),
      );
      setMdFileList(mdFiles);
    } catch {
      setMdFileList([]);
    } finally {
      setMdFileLoading(false);
    }
  };

  const handleStartExtraction = async () => {
    if (!selectedFileId) { message.warning('请选择要转换的Markdown文件'); return; }
    if (!selectedModelKey) { message.warning('请先选择提取模型'); return; }
    if (!ontologyName.trim()) { message.warning('请定义本体模型名称'); return; }
    if (!versionName.trim()) { message.warning('请定义本体模型版本号名称'); return; }
    if (!VERSION_NAME_PATTERN.test(versionName.trim())) {
      message.warning('版本名称仅支持中英文/数字/空格/下划线/短横线，且不超过50个字符');
      return;
    }

    setExtractPhase('extracting');
    setStreamContent('');
    setExtractionResult(null);

    try {
      const [providerId, modelId] = selectedModelKey.split('::');

      const abortController = new AbortController();
      abortControllerRef.current = abortController;

      // 直接传递 fileId，由后端读取文件内容（与文件转Markdown相同的方式）
      await importFromMarkdownStream(
        selectedFileId,
        providerId || '',
        modelId || '',
        systemPrompt.trim(),
        (content: string) => { setStreamContent(prev => prev + content); },
        (result: OntologyExtractionResult) => {
          const safeResult: OntologyExtractionResult = {
            name: result?.name || '',
            description: result?.description || '',
            classes: Array.isArray(result?.classes) ? result.classes : [],
            objectProperties: Array.isArray(result?.objectProperties) ? result.objectProperties : [],
            dataProperties: Array.isArray(result?.dataProperties) ? result.dataProperties : [],
            rules: Array.isArray(result?.rules) ? result.rules : [],
            ttlContent: result?.ttlContent || '',
          };
          setExtractionResult(safeResult);
          setExtractPhase('done');
          message.success('本体模型自动提取完成');
        },
        (error: string) => {
          message.error('本体提取失败: ' + error);
          setExtractPhase('paused');
        },
        abortController.signal,
      );
    } catch (error: any) {
      if (error.name !== 'AbortError') {
        message.error('本体提取失败: ' + (error.message || '未知错误'));
        setExtractPhase('paused');
      }
    } finally {
      abortControllerRef.current = null;
    }
  };

  const handlePauseExtraction = () => {
    if (abortControllerRef.current) {
      abortControllerRef.current.abort();
      setExtractPhase('paused');
      message.info('已暂停提取');
    }
  };

  const handleRetryExtraction = () => {
    handleStartExtraction();
  };

  const handleSaveResult = async () => {
    if (!extractionResult) return;
    setSaving(true);
    try {
      const saved = await saveOntologyVersion({
        name: ontologyName.trim(),
        versionName: versionName.trim(),
        description: extractionResult.description || '',
        classes: extractionResult.classes || [],
        objectProperties: extractionResult.objectProperties || [],
        dataProperties: extractionResult.dataProperties || [],
        rules: extractionResult.rules || [],
        ttlContent: extractionResult.ttlContent || '',
      });
      message.success(`本体模型保存成功，版本 v${saved.version}`);
      setExtractModalVisible(false);
      setExtractionResult(null);
      setStreamContent('');
      setSelectedFileId('');
    setSystemPrompt(DEFAULT_SYSTEM_PROMPT);
    setShowPromptEditor(false);
      setSelectedVersionId(saved.id);
      await loadAllVersions();
    } catch (error: any) {
      message.error('保存失败: ' + (error.message || '未知错误'));
    } finally {
      setSaving(false);
    }
  };

  // ===== TTL文件直接导入 =====
  const handleOpenImportTtlModal = () => {
    setImportTtlModalVisible(true);
    setImportTtlName('');
    setImportTtlVersionName('');
    setTtlUploadFile(null);
  };

  const handleImportTtl = async () => {
    if (!importTtlName.trim()) { message.warning('请输入本体模型名称'); return; }
    if (!ttlUploadFile) { message.warning('请选择要导入的TTL文件'); return; }
    if (!importTtlVersionName.trim()) { message.warning('请输入版本号名称'); return; }
    if (!VERSION_NAME_PATTERN.test(importTtlVersionName.trim())) {
      message.warning('版本名称仅支持中英文/数字/空格/下划线/短横线，且不超过50个字符');
      return;
    }

    setImportTtlLoading(true);
    try {
      // 先上传文件到文件管理系统
      const formData = new FormData();
      formData.append('file', ttlUploadFile);
      const uploaded = await uploadFile(formData);

      // 再调用导入接口
      const saved = await importTtlFile(uploaded.id, importTtlName.trim(), importTtlVersionName.trim());
      message.success(`TTL本体模型导入成功，版本 v${saved.version}`);
      setImportTtlModalVisible(false);
      setSelectedVersionId(saved.id);
      await loadAllVersions();
    } catch (error: any) {
      message.error('导入失败: ' + (error.message || '未知错误'));
    } finally {
      setImportTtlLoading(false);
    }
  };

  // ===== TTL 查看 =====
  const handleViewTtl = async (ontologyId: string) => {
    setTtlContent('');
    setTtlVisible(true);
    setTtlLoading(true);
    try {
      const content = await getTtlContent(ontologyId);
      setTtlContent(content || '暂无 TTL 内容');
    } catch {
      setTtlContent('加载失败');
    } finally {
      setTtlLoading(false);
    }
  };

  // ===== TTL 在线编辑 =====
  const handleEditTtl = async (ontologyId: string) => {
    setEditTtlId(ontologyId);
    setEditTtlContent('');
    setEditTtlVisible(true);
    setEditTtlLoading(true);
    try {
      const content = await getTtlContent(ontologyId);
      setEditTtlContent(content || '');
    } catch {
      setEditTtlContent('');
      message.error('加载TTL内容失败');
    } finally {
      setEditTtlLoading(false);
    }
  };

  const handleSaveEditTtl = async () => {
    if (!editTtlId) return;
    setEditTtlSaving(true);
    try {
      await updateTtlContent(editTtlId, editTtlContent);
      message.success('TTL文件保存成功');
      setEditTtlVisible(false);
      // 如果当前选中的版本就是编辑的版本，刷新图可视化
      if (selectedVersionId === editTtlId) {
        loadGraphData(editTtlId);
      }
      await loadAllVersions();
    } catch {
      message.error('TTL文件保存失败');
    } finally {
      setEditTtlSaving(false);
    }
  };

  // ===== TTL 导出 =====
  const handleExportTtl = async (ontologyId: string, name: string, version: string) => {
    try {
      const blob = await exportOntology(ontologyId);
      if (!blob || !(blob instanceof Blob) || blob.size === 0) {
        message.error('导出失败：TTL 文件内容为空，请先完成本体提取');
        return;
      }
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `${name || 'ontology'}_v${version || '1.0.0'}.ttl`;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
      message.success('本体模型TTL导出成功');
    } catch (e: any) {
      console.error('导出TTL失败:', e);
      message.error('导出失败：' + (e?.response?.status === 404 ? 'TTL 文件不存在，请先完成本体提取' : (e.message || '未知错误')));
    }
  };

  // ===== TTL 校验 & 推理验证 =====

  // 获取某层校验的 Steps 状态
  const getLayerStatus = (result: any, layerIdx: number): 'finish' | 'error' | 'wait' | 'process' => {
    if (!Array.isArray(result.layers) || result.layers.length <= layerIdx) return 'wait';
    const layer = result.layers[layerIdx];
    if (layer.passed) return 'finish';
    return 'error';
  };

  const handleOpenValidate = (ver: OntologyVersion) => {
    setValidateTarget({ id: ver.id, name: ver.name, version: ver.version });
    setValidateResult(null);
    setAutoFixModalVisible(false);
    setSelectedFixIndices([]);
    setHermitResult(null);
    setPelletResult(null);
    setInstantiateResult(null);
    setSparqlResult(null);
    setSparqlQuery('');
    setValidateActiveTab('validate');
    setProtegeActiveTab('graph');
    setValidateModalVisible(true);
  };

  // ===== Protégé 可视化精修 =====
  const loadProtegeData = useCallback(async () => {
    if (!validateTarget) return;
    setProtegeLoading(true);
    setSelectedNode(null);
    setSelectedEdge(null);
    try {
      const [classes, properties] = await Promise.all([
        getObjectTypes(validateTarget.id),
        getLinkTypes(validateTarget.id),
      ]);
      setProtegeClasses(classes || []);
      setProtegeProperties(properties || []);
    } catch (e: any) {
      message.error('加载本体数据失败: ' + (e.message || '未知错误'));
    } finally {
      setProtegeLoading(false);
    }
    // 并行加载规则
    try {
      setRulesLoading(true);
      const rules = await getRulesByOntology(validateTarget.id);
      setProtegeRules(rules || []);
    } catch {
      setProtegeRules([]);
    } finally {
      setRulesLoading(false);
    }
    // 加载个体（Named Individuals）通过 SPARQL 查询
    try {
      const individualsResult = await executeSparqlQuery(validateTarget.id,
        `PREFIX owl: <http://www.w3.org/2002/07/owl#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
SELECT ?individual ?label ?type WHERE {
  ?individual a owl:NamedIndividual .
  OPTIONAL { ?individual rdfs:label ?label }
  OPTIONAL { ?individual rdf:type ?type . FILTER(?type != owl:NamedIndividual) }
}`);
      const bindings = individualsResult?.bindings || [];
      // 合并同一个体可能有的多个 type
      const individualMap = new Map<string, any>();
      for (const row of bindings) {
        const iri = row.individual || '';
        if (!iri) continue;
        if (!individualMap.has(iri)) {
          individualMap.set(iri, { iri, label: row.label || '', types: [] });
        }
        if (row.type && !individualMap.get(iri)!.types.includes(row.type)) {
          individualMap.get(iri)!.types.push(row.type);
        }
      }
      setProtegeIndividuals(Array.from(individualMap.values()));
    } catch {
      setProtegeIndividuals([]);
    }
  }, [validateTarget]);

  const renderProtegeGraph = useCallback(async () => {
    if (!protegeGraphRef.current) return;
    if (protegeGraphInstRef.current) {
      // 清理事件监听器
      const oldGraph = protegeGraphInstRef.current;
      if (oldGraph.__contextMenuClickHandler) {
        document.removeEventListener('click', oldGraph.__contextMenuClickHandler, true);
      }
      oldGraph.destroy();
      protegeGraphInstRef.current = null;
    }
    if (protegeClasses.length === 0 && protegeProperties.length === 0) return;

    try {
      const { Graph: G6Graph } = await import('@antv/g6');
      const hasInheritance = protegeClasses.some((c: any) => c.parentIri);

      // 构建颜色映射（不同对象类型使用不同颜色）
      const classColorMap: Record<string, string> = {};
      protegeClasses.forEach((cls: any, i: number) => {
        classColorMap[cls.iri || cls.id] = NODE_COLORS[i % NODE_COLORS.length];
      });

      const isMindmap = protegeViewMode === 'mindmap';

      // 构建节点 — 圆形节点
      const nodes: any[] = protegeClasses.map((cls: any, i: number) => {
        const label = cls.label || cls.iri?.split('/').pop() || `Class${i}`;
        const color = NODE_COLORS[i % NODE_COLORS.length];
        const isRoot = !cls.parentIri;

        if (isMindmap) {
          // 思维导图模式：圆形，节点内嵌标签
          const nodeSize = isRoot ? 56 : 40;
          return {
            id: cls.iri || cls.id || `class-${i}`,
            label,
            data: { ...cls, colorIndex: i, color },
            style: {
              fill: '#fff',
              stroke: color,
              lineWidth: 2.5,
              shadowColor: 'rgba(0,0,0,0.08)',
              shadowBlur: 8,
              labelText: label,
              labelFill: '#333',
              labelFontSize: isRoot ? 12 : 11,
              labelFontWeight: 'normal',
              labelLineHeight: 14,
              labelWordWrap: true,
              size: nodeSize,
            },
            type: 'circle',
          };
        }

        // 图形模式：圆形，标签居中
        const nodeSize = isRoot ? 50 : 36;
        return {
          id: cls.iri || cls.id || `class-${i}`,
          label,
          data: { ...cls, colorIndex: i, color },
          style: {
            fill: '#fff',
            stroke: color,
            lineWidth: isRoot ? 2.5 : 1.5,
            shadowColor: 'rgba(0,0,0,0.08)',
            shadowBlur: 6,
            labelText: label,
            labelFill: '#1a1a1a',
            labelFontSize: isRoot ? 14 : 12,
            labelFontWeight: isRoot ? 700 : 500,
            labelPlacement: 'center' as const,
            size: nodeSize,
          },
          type: 'circle',
        };
      });

      // 构建边：对象属性 + 继承关系
      const edges: any[] = [];
      protegeProperties.forEach((prop: any, i: number) => {
        const sourceLabel = prop.sourceType || prop.domain;
        const targetLabel = prop.targetType || prop.range;
        if (!sourceLabel || !targetLabel) return;
        const sourceNode = protegeClasses.find((c: any) => c.label === sourceLabel || c.iri === sourceLabel);
        const targetNode = protegeClasses.find((c: any) => c.label === targetLabel || c.iri === targetLabel);
        if (!sourceNode || !targetNode) return;
        const edgeColor = classColorMap[sourceNode.iri || sourceNode.id] || '#666';
        edges.push({
          id: `edge-${i}-${prop.id || i}`,
          source: sourceNode.iri || sourceNode.id,
          target: targetNode.iri || targetNode.id,
          label: prop.label || prop.iri?.split('/').pop() || '',
          data: { ...prop },
          style: {
            stroke: edgeColor,
            lineWidth: isMindmap ? 1 : 1.5,
            opacity: isMindmap ? 0.4 : 0.7,
            endArrow: true,
            endArrowFill: edgeColor,
            endArrowSize: 6,
            labelText: isMindmap ? '' : (prop.label || prop.iri?.split('/').pop() || ''),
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

      // 继承边
      protegeClasses.forEach((cls: any, i: number) => {
        if (cls.parentIri) {
          const parentNode = protegeClasses.find((c: any) => c.iri === cls.parentIri || c.label === cls.parentIri);
          if (parentNode && (parentNode.iri || parentNode.id) !== (cls.iri || cls.id)) {
            if (isMindmap) {
              // 思维导图模式：有机曲线连接
              const childColor = NODE_COLORS[i % NODE_COLORS.length];
              edges.push({
                id: `inherit-${i}`,
                source: parentNode.iri || parentNode.id,
                target: cls.iri || cls.id,
                data: { isInherit: true },
                type: 'cubic-horizontal',
                style: {
                  stroke: childColor,
                  lineWidth: 2,
                  opacity: 0.6,
                  endArrow: false,
                },
              });
            } else {
              edges.push({
                id: `inherit-${i}`,
                source: cls.iri || cls.id,
                target: parentNode.iri || parentNode.id,
                data: { isInherit: true },
                type: 'line',
                style: {
                  stroke: '#888',
                  lineWidth: 1.2,
                  lineDash: [6, 4],
                  opacity: 0.6,
                  endArrow: true,
                  endArrowSize: 10,
                  endArrowFill: '#fff',
                  endArrowStroke: '#888',
                  labelText: '',
                },
              });
            }
          }
        }
      });

      const container = protegeGraphRef.current;
      if (!container) return;

      // 获取外层滚动容器
      const scrollContainer = container.parentElement;
      const containerWidth = scrollContainer?.offsetWidth || 800;
      const containerHeight = scrollContainer?.offsetHeight || 650;

      // 根据视图模式选择布局
      let layoutConfig: any;
      if (isMindmap) {
        // 思维导图：以根类为中心的径向树形布局
        if (hasInheritance) {
          layoutConfig = {
            type: 'dagre',
            rankdir: 'TB', // 改为从上到下，控制宽度
            nodesep: 35,
            ranksep: 70,
            preventOverlap: true,
          };
        } else {
          layoutConfig = {
            type: 'radial',
            unitRadius: 60,
            maxIteration: 1000,
            preventOverlap: true,
            nodeSpacing: 30,
          };
        }
      } else {
        // 图形模式：强制使用紧凑布局，确保16:9比例
        if (hasInheritance) {
          // 有继承关系：层次布局，紧凑排列
          layoutConfig = {
            type: 'dagre',
            rankdir: 'TB',
            nodesep: 25,
            ranksep: 50,
            preventOverlap: true,
            align: 'UL', // 上左对齐，更紧凑
          };
        } else {
          // 无继承关系：力导向布局
          layoutConfig = {
            type: 'force',
            preventOverlap: true,
            nodeSpacing: 30,
            linkDistance: 100,
            nodeStrength: -200,
            edgeStrength: 100,
            collideStrength: 0.9,
          };
        }
      }

            // 计算初始画布尺寸，确保足够大以容纳所有节点
      const minCanvasSize = 800;
      const nodeSizeFactor = isMindmap ? 120 : 100;
      const estimatedSize = Math.max(minCanvasSize, Math.sqrt(protegeClasses.length) * nodeSizeFactor * 2);
      const initialWidth = Math.max(containerWidth, estimatedSize);
      const initialHeight = Math.max(containerHeight, estimatedSize);

      const graph: any = new G6Graph({
        container,
        width: initialWidth,
        height: initialHeight,
        data: { nodes, edges },
        layout: layoutConfig,
        node: {
          style: {
            labelText: (d: any) => d.label || '',
            labelPlacement: 'center',
            cursor: 'move',
          },
          state: {
            selected: { lineWidth: 3, shadowBlur: 12, shadowColor: 'rgba(22,119,255,0.4)' },
            hover: { lineWidth: 3, shadowBlur: 12, shadowColor: 'rgba(22,119,255,0.3)' },
          },
        },
        edge: {
          type: isMindmap ? 'cubic-horizontal' : 'line',
          style: { endArrow: true, cursor: 'pointer' },
          state: {
            selected: { lineWidth: 3, stroke: '#1677ff' },
            hover: { lineWidth: 2, stroke: '#1677ff' },
          },
        },
        behaviors: [
          'drag-canvas',
          {
            type: 'zoom-canvas',
            sensitivity: 2,
            trigger: 'wheel',
          },
          {
            type: 'drag-element',
            key: 'drag-element',
            enable: (evt: any) => evt.targetType === 'node' && !edgeCreating,
          },
          'click-select',
          {
            type: 'create-edge',
            key: 'create-edge',
            trigger: 'drag',
            enable: (evt: any) => {
              // 只有在连线创建模式且从指定源节点开始拖拽时才启用
              if (!edgeCreatingRef.current || !contextMenuNodeRef.current) return false;
              if (evt.targetType !== 'node') return false;
              // 只允许从右键选中的源节点开始拖拽
              const dragNodeId = evt.target?.id;
              return dragNodeId === contextMenuNodeRef.current.id;
            },
            onFinish: (edgeData: any) => {
              const sourceId = edgeData.source;
              const targetId = edgeData.target;

              // 清除源节点的选中状态
              if (contextMenuNodeRef.current?.id) {
                graph.setElementState(contextMenuNodeRef.current.id, 'selected', false);
              }

              setEdgeDraft({ sourceId, targetId });
              setCreateEdgeModalVisible(true);
              setEdgeCreating(false);
              setContextMenuNode(null);

              // 基于语义自动生成默认值
              const sourceNode = protegeClasses.find((c: any) => c.iri === sourceId || c.id === sourceId);
              const targetNode = protegeClasses.find((c: any) => c.iri === targetId || c.id === targetId);

              const sourceLabel = sourceNode?.label || '';
              const targetLabel = targetNode?.label || '';

              const autoLabel = targetLabel ? `has${targetLabel}` : 'hasRelation';
              const cleanLabel = (label: string) => (label || '').replace(/[^a-zA-Z0-9]/g, '');
              const autoIri = `http://ontomind.org/ontology/${validateTarget?.id}#${cleanLabel(sourceLabel)}To${cleanLabel(targetLabel)}`;
              const autoDescription = sourceLabel && targetLabel ? `${sourceLabel} 到 ${targetLabel} 的关系` : '';

              createEdgeForm.setFieldsValue({
                label: autoLabel,
                iri: autoIri,
                description: autoDescription,
              });

              // 删除临时创建的边
              setTimeout(() => {
                if (edgeData.id) graph.deleteData(edgeData.id);
              }, 100);
            },
          },
        ],
        plugins: [
          {
            type: 'tooltip',
            key: 'tooltip',
            enterable: true,
            getContent: (evt: any, items: any[]) => {
              const { targetType } = evt;
              if (!items || items.length === 0) return '';

              const item = items[0]; // 获取元素数据

              // 边的tooltip
              if (targetType === 'edge') {
                const edgeId = item.id || '';

                if (edgeId.startsWith('inherit-')) {
                  // 继承线
                  const result: string[] = ['<b style="color:#888">继承关系</b>'];
                  const sourceId = item.source;
                  const targetId = item.target;
                  const sourceClass = protegeClasses.find((c: any) => c.iri === sourceId || c.id === sourceId);
                  const targetClass = protegeClasses.find((c: any) => c.iri === targetId || c.id === targetId);
                  const sourceLabel = sourceClass?.label || sourceId?.split('/').pop() || '';
                  const targetLabel = targetClass?.label || targetId?.split('/').pop() || '';
                  result.push(`<span>${sourceLabel} 继承自 ${targetLabel}</span>`);
                  return `<div style="padding:8px 12px;font-size:12px;line-height:1.8">${result.join('<br/>')}</div>`;
                }

                // 对象属性关系线
                const d = item.data || {};
                const result: string[] = [];
                // 显示关系名称
                if (d.label) {
                  result.push(`<b>${d.label}</b>`);
                }
                // 显示定义域→值域
                if (d.sourceType && d.targetType) {
                  result.push(`<span style="color:#888">${d.sourceType} → ${d.targetType}</span>`);
                }
                // 显示IRI
                if (d.iri) {
                  result.push(`<span style="color:#999">IRI: ${d.iri}</span>`);
                }
                // 显示描述
                if (d.description) {
                  result.push(d.description);
                }
                // 如果没有任何信息，显示默认
                if (result.length === 0) {
                  result.push('<span style="color:#888">对象属性关系</span>');
                }
                return `<div style="padding:8px 12px;font-size:12px;line-height:1.8">${result.join('<br/>')}</div>`;
              }

              // 节点tooltip
              if (targetType === 'node') {
                const d = item.data || {};
                const result: string[] = [];
                // 显示类名称
                const label = d.label || item.label;
                if (label) {
                  result.push(`<b>${label}</b>`);
                }
                // 显示IRI
                if (d.iri) {
                  result.push(`<span style="color:#999">IRI: ${d.iri}</span>`);
                }
                // 显示描述
                if (d.description) {
                  result.push(d.description);
                }
                if (result.length === 0) {
                  result.push('<span style="color:#888">对象类型</span>');
                }
                return `<div style="padding:8px 12px;font-size:12px;line-height:1.8">${result.join('<br/>')}</div>`;
              }

              return '';
            },
          },
          {
            type: 'contextmenu',
            key: 'contextmenu',
            trigger: 'contextmenu',
            offset: [0, 0],
            getContent: (evt: any) => {
              const { targetType } = evt;
              if (targetType !== 'node') return '';
              const nodeId = evt.target?.id || '';
              return `<ul class="g6-contextmenu-ul" style="list-style:none;padding:4px 0;margin:0;min-width:100px;">
                <li class="g6-contextmenu-li" value="add-edge" data-node-id="${nodeId}" style="padding:8px 12px;cursor:pointer;font-size:13px;">+关系</li>
              </ul>`;
            },
            onOpenChange: (open: boolean) => {
              setContextMenuVisible(open);
            },
          },
        ],
      });

      graph.render();

      // 右键菜单点击处理 - 使用 document 事件委托
      const handleContextMenuClick = (evt: MouseEvent) => {
        const target = evt.target as HTMLElement;
        const value = target?.getAttribute?.('value');
        const nodeId = target?.getAttribute?.('data-node-id');
        if (value === 'add-edge' && nodeId) {
          evt.preventDefault();
          evt.stopPropagation();
          setEdgeCreating(true);
          setContextMenuNode({ id: nodeId });
          // 标记源节点为选中状态
          try {
            graph.setElementState(nodeId, 'selected', true);
          } catch {}
        }
      };

      document.addEventListener('click', handleContextMenuClick, true);

      // 保存事件处理器引用，用于清理
      (graph as any).__contextMenuClickHandler = handleContextMenuClick;

      // 渲染完成后确保所有内容完整可见并居中
      const centerGraph = () => {
        try {
          // 先将画布尺寸设为容器尺寸
          if (scrollContainer) {
            graph.setSize(scrollContainer.offsetWidth, scrollContainer.offsetHeight);
          }
          // fitView 自动缩放使所有内容适配视口，padding 确保边距
          graph.fitView(50);
          // fitCenter 将内容居中
          graph.fitCenter();
        } catch { /* ignore */ }
      };
      // 延迟执行确保布局已完成
      setTimeout(centerGraph, 200);
      setTimeout(centerGraph, 500);

      // 画布点击取消连线创建模式
      graph.on('canvas:click', () => {
        if (edgeCreatingRef.current) {
          // 取消源节点的选中状态
          if (contextMenuNodeRef.current?.id) {
            graph.setElementState(contextMenuNodeRef.current.id, 'selected', false);
          }
          setEdgeCreating(false);
          setContextMenuNode(null);
        }
        setSelectedNode(null);
        setSelectedEdge(null);
      });

      // 监听布局完成后确保内容完整可见并居中
      graph.on('afterlayout', () => {
        // 布局完成后自适应视图并居中
        setTimeout(() => {
          try {
            if (scrollContainer) {
              graph.setSize(scrollContainer.offsetWidth, scrollContainer.offsetHeight);
            }
            graph.fitView(50);
            graph.fitCenter();
          } catch { /* ignore */ }
        }, 100);
      });

      // 监听鼠标滚轮缩放事件，同步更新状态
      graph.on('wheel', (evt: any) => {
        const zoom = graph.getZoom();
        setGraphZoom(zoom);
      });

      // 单击节点 - 仅选中，不弹编辑框
      graph.on('node:click', (evt: any) => {
        const nodeId = evt.target?.id || evt.itemId;
        const nodeData = graph.getNodeData(nodeId);
        if (nodeData?.data) {
          setSelectedNode(nodeData.data);
          setSelectedEdge(null);
        }
      });

      // 双击节点 - 弹出对象编辑框
      graph.on('node:dblclick', (evt: any) => {
        const nodeId = evt.target?.id || evt.itemId;
        const nodeData = graph.getNodeData(nodeId);
        if (nodeData?.data) {
          setSelectedNode(nodeData.data);
          setSelectedEdge(null);
          // 打开编辑类对话框
          form.setFieldsValue({
            iri: nodeData.data.iri || '',
            label: nodeData.data.label || '',
            parentIri: nodeData.data.parentIri || '',
            description: nodeData.data.description || '',
          });
          setEditClassModalVisible(true);
        }
      });

      // 双击边 - 显示关系编辑框（继承线不处理）
      graph.on('edge:dblclick', (evt: any) => {
        const edgeId = evt.target?.id || evt.itemId;
        if (!edgeId) return;

        // 继承边（ID 以 inherit- 开头）不处理
        if (edgeId.startsWith('inherit-')) {
          return;
        }

        const edgeData = graph.getEdgeData(edgeId);
        if (edgeData?.data && edgeData.data.id) {
          setSelectedEdge(edgeData.data);
          setSelectedNode(null);
          dblclickEditEdgeForm.setFieldsValue({
            label: edgeData.data.label,
            iri: edgeData.data.iri,
            description: edgeData.data.description,
          });
          setDblclickEditEdgeModalVisible(true);
        }
      });

      // 节点拖拽结束 - 保存位置到后端
      graph.on('node:dragend', async (evt: any) => {
        const nodeId = evt.target?.id || evt.itemId;
        const nodeData = graph.getNodeData(nodeId);
        if (nodeData && validateTarget) {
          // 使用数据库 id 而不是 IRI
          const dbId = nodeData.data?.id;
          if (!dbId) return;

          // 获取节点位置
          const position = { x: nodeData.data?.x || 0, y: nodeData.data?.y || 0 };

          try {
            await updateObjectPosition(validateTarget.id, dbId, position);
            message.success('位置已保存');
          } catch (e) {
            console.error('保存位置失败', e);
          }
        }
      });

      protegeGraphInstRef.current = graph;
    } catch (e) {
      console.error('G6 初始化失败:', e);
    }
  }, [protegeClasses, protegeProperties, protegeViewMode, validateTarget, createEdgeForm, dblclickEditEdgeForm, form]);

  useEffect(() => {
    if (validateTarget && protegeClasses.length >= 0) {
      renderProtegeGraph();
    }
    return () => {
      if (protegeGraphInstRef.current) {
        protegeGraphInstRef.current.destroy();
        protegeGraphInstRef.current = null;
      }
    };
  }, [validateTarget, protegeClasses, protegeProperties, renderProtegeGraph, protegeViewMode]);

  // 画布缩放控制
  const handleZoomIn = useCallback(() => {
    const graph = protegeGraphInstRef.current;
    if (!graph) return;
    const currentZoom = graph.getZoom();
    const newZoom = Math.min(currentZoom * 1.2, 3);
    graph.zoomTo(newZoom);
    setGraphZoom(newZoom);
  }, []);

  const handleZoomOut = useCallback(() => {
    const graph = protegeGraphInstRef.current;
    if (!graph) return;
    const currentZoom = graph.getZoom();
    const newZoom = Math.max(currentZoom / 1.2, 0.3);
    graph.zoomTo(newZoom);
    setGraphZoom(newZoom);
  }, []);

  const handleZoomReset = useCallback(() => {
    const graph = protegeGraphInstRef.current;
    if (!graph) return;
    graph.zoomTo(1);
    graph.fitView(20);
    setGraphZoom(1);
  }, []);

  // 编辑类
  const handleEditClass = () => {
    if (!selectedNode) return;
    form.setFieldsValue({
      iri: selectedNode.iri || '',
      label: selectedNode.label || '',
      parentIri: selectedNode.parentIri || '',
      description: selectedNode.description || '',
    });
    setEditClassModalVisible(true);
  };

  const handleDeleteClass = async () => {
    if (!validateTarget || !selectedNode) return;
    try {
      await deleteObjectType(validateTarget.id, selectedNode.id);
      message.success('对象类型已删除');
      setSelectedNode(null);
      await loadProtegeData();
    } catch (e: any) {
      message.error('删除失败: ' + (e.message || '未知错误'));
    }
  };

  const handleDeleteClassById = async (id: string) => {
    if (!validateTarget) return;
    try {
      await deleteObjectType(validateTarget.id, id);
      message.success('对象类型已删除');
      await loadProtegeData();
    } catch (e: any) {
      message.error('删除失败: ' + (e.message || '未知错误'));
    }
  };

  // 拖拽创建关系
  const handleCreateEdge = async () => {
    if (!validateTarget || !edgeDraft) return;
    try {
      const values = await createEdgeForm.validateFields();
      setCreateEdgeSubmitting(true);
      const sourceNode = protegeClasses.find((c: any) => c.iri === edgeDraft.sourceId);
      const targetNode = protegeClasses.find((c: any) => c.iri === edgeDraft.targetId);

      await createLinkType(validateTarget.id, {
        iri: values.iri,
        label: values.label,
        sourceType: sourceNode?.label || edgeDraft.sourceId,
        targetType: targetNode?.label || edgeDraft.targetId,
        description: values.description,
      });

      message.success('关系创建成功');
      setCreateEdgeModalVisible(false);
      createEdgeForm.resetFields();
      setEdgeDraft(null);
      await loadProtegeData();
    } catch (e: any) {
      message.error('创建失败: ' + (e.message || '未知错误'));
    } finally {
      setCreateEdgeSubmitting(false);
    }
  };

  // 双击编辑关系
  const handleDblclickEditEdge = async () => {
    if (!validateTarget || !dblclickSelectedEdge) return;
    try {
      const values = await dblclickEditEdgeForm.validateFields();
      setDblclickEditEdgeSubmitting(true);

      await updateLinkType(validateTarget.id, dblclickSelectedEdge.id, {
        label: values.label,
        iri: values.iri,
        description: values.description,
      });

      message.success('关系已更新');
      setDblclickEditEdgeModalVisible(false);
      await loadProtegeData();
    } catch (e: any) {
      message.error('更新失败: ' + (e.message || '未知错误'));
    } finally {
      setDblclickEditEdgeSubmitting(false);
    }
  };

  const handleSaveEditClass = async () => {
    if (!validateTarget || !selectedNode) return;
    try {
      const values = await form.validateFields();
      setEditClassSaving(true);
      await updateObjectType(validateTarget.id, selectedNode.id, values);
      message.success('对象类型更新成功');
      setEditClassModalVisible(false);
      await loadProtegeData();
    } catch (e: any) {
      if (e.errorFields) return;
      message.error('更新失败: ' + (e.message || '未知错误'));
    } finally {
      setEditClassSaving(false);
    }
  };

  // 类层次表格列定义
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const buildClassColumns = (classList: any[]): any => {
    // 构建合并数据源
    const groupMap: Record<string, any[]> = {};
    const order: string[] = [];
    (classList || []).forEach((cls: any) => {
      const pKey = cls.parentIri || '__top__';
      if (!groupMap[pKey]) { groupMap[pKey] = []; order.push(pKey); }
      groupMap[pKey].push({ ...cls, _parentKey: pKey, _rowSpan: 0 });
    });
    // 计算每个分组的行数
    const allRows: any[] = [];
    order.forEach((pKey) => {
      const rows = groupMap[pKey] || [];
      rows.forEach((r, idx) => {
        r._rowSpan = idx === 0 ? rows.length : 0;
      });
      allRows.push(...rows);
    });

    const columns = [
      {
        title: '父类', key: 'parent', width: 180,
        onCell: (record: any) => ({ rowSpan: record._rowSpan }),
        render: (_: any, record: any) => {
          if (record._parentKey === '__top__') return <Tag color="gold">顶级类</Tag>;
          const parent = classList.find((c: any) => c.iri === record._parentKey || c.label === record._parentKey);
          const colorIdx = classList.indexOf(parent);
          return <Tag color={NODE_COLORS[colorIdx % NODE_COLORS.length]}>{parent?.label || record._parentKey?.split('/').pop() || '-'}</Tag>;
        },
      },
      {
        title: '子类', dataIndex: 'label', key: 'label', width: 160,
        render: (text: string, record: any) => (
          <Tag color={NODE_COLORS[classList.indexOf(record) % NODE_COLORS.length]}>{text || '-'}</Tag>
        ),
      },
      {
        title: 'IRI', dataIndex: 'iri', key: 'iri', ellipsis: true,
        render: (text: string) => <Tooltip title={text}><Text copyable style={{ fontSize: 12 }}>{text}</Text></Tooltip>,
      },
      {
        title: '描述', dataIndex: 'description', key: 'description', ellipsis: true,
        render: (text: string) => <Text type="secondary" style={{ fontSize: 12 }}>{text || '-'}</Text>,
      },
      {
        title: '操作', key: 'actions', width: 140,
        render: (_: any, record: any) => (
          <Space size="small">
            <Button size="small" type="link" onClick={() => { setSelectedNode(record); handleEditClass(); }}>编辑</Button>
            <Popconfirm title={`确认删除类「${record.label}」？`} onConfirm={() => handleDeleteClassById(record.id)} okText="删除" cancelText="取消">
              <Button size="small" type="link" danger>删除</Button>
            </Popconfirm>
          </Space>
        ),
      },
    ];
    return { columns, dataSource: allRows };
  };

  // 添加类
  const handleAddClass = () => {
    form.resetFields();
    if (validateTarget) {
      form.setFieldsValue({ iri: `http://example.org/ontology#NewClass` });
    }
    setAddClassModalVisible(true);
  };

  const handleSaveAddClass = async () => {
    if (!validateTarget) return;
    try {
      const values = await form.validateFields();
      setEditClassSaving(true);
      await createObjectType(validateTarget.id, values);
      message.success('对象类型创建成功');
      setAddClassModalVisible(false);
      await loadProtegeData();
    } catch (e: any) {
      if (e.errorFields) return;
      message.error('创建失败: ' + (e.message || '未知错误'));
    } finally {
      setEditClassSaving(false);
    }
  };

  // 编辑关系
  const handleEditLink = () => {
    if (!selectedEdge) return;
    linkForm.setFieldsValue({
      iri: selectedEdge.iri || '',
      label: selectedEdge.label || '',
      sourceType: selectedEdge.sourceType || '',
      targetType: selectedEdge.targetType || '',
      description: selectedEdge.description || '',
    });
    setEditLinkModalVisible(true);
  };

  const handleSaveEditLink = async () => {
    if (!validateTarget || !selectedEdge) return;
    try {
      const values = await linkForm.validateFields();
      setEditLinkSaving(true);
      await updateLinkType(validateTarget.id, selectedEdge.id, values);
      message.success('关系更新成功');
      setEditLinkModalVisible(false);
      await loadProtegeData();
    } catch (e: any) {
      if (e.errorFields) return;
      message.error('更新失败: ' + (e.message || '未知错误'));
    } finally {
      setEditLinkSaving(false);
    }
  };

  const handleDeleteLink = async () => {
    if (!validateTarget || !selectedEdge) return;
    try {
      await deleteLinkType(validateTarget.id, selectedEdge.id);
      message.success('关系已删除');
      setSelectedEdge(null);
      await loadProtegeData();
    } catch (e: any) {
      message.error('删除失败: ' + (e.message || '未知错误'));
    }
  };

  const handleDeleteLinkById = async (id: string) => {
    if (!validateTarget) return;
    try {
      await deleteLinkType(validateTarget.id, id);
      message.success('关系已删除');
      await loadProtegeData();
    } catch (e: any) {
      message.error('删除失败: ' + (e.message || '未知错误'));
    }
  };

  // 添加关系
  const handleAddLink = () => {
    linkForm.resetFields();
    setAddLinkModalVisible(true);
  };

  const handleSaveAddLink = async () => {
    if (!validateTarget) return;
    try {
      const values = await linkForm.validateFields();
      setEditLinkSaving(true);
      await createLinkType(validateTarget.id, values);
      message.success('关系创建成功');
      setAddLinkModalVisible(false);
      await loadProtegeData();
    } catch (e: any) {
      if (e.errorFields) return;
      message.error('创建失败: ' + (e.message || '未知错误'));
    } finally {
      setEditLinkSaving(false);
    }
  };

  // 导出本体视图为JPG图片（白色背景，包含图例，裁剪空白）
  const handleExportProtegeGraph = useCallback(async () => {
    const graph = protegeGraphInstRef.current;
    const container = protegeGraphRef.current;
    if (!graph || !container) {
      message.warning('请先加载本体视图');
      return;
    }

    try {
      message.loading({ content: '正在导出本体视图...', key: 'exportGraph' });

      // 先让图形自适应视图，确保所有内容可见
      try {
        graph.fitView(40);
      } catch { /* ignore */ }

      // 等待一帧确保渲染完成
      await new Promise(resolve => setTimeout(resolve, 100));

      // 获取G6渲染的canvas
      const canvasList = container.querySelectorAll('canvas');
      if (!canvasList || canvasList.length === 0) {
        message.error('无法获取画布元素');
        return;
      }

      // 找到主canvas（通常是最大的那个）
      let mainCanvas: HTMLCanvasElement | null = null;
      let maxArea = 0;
      canvasList.forEach((canvas: Element) => {
        const htmlCanvas = canvas as HTMLCanvasElement;
        const area = htmlCanvas.width * htmlCanvas.height;
        if (area > maxArea) {
          maxArea = area;
          mainCanvas = htmlCanvas;
        }
      });

      if (!mainCanvas) {
        message.error('无法获取主画布');
        return;
      }

      // 获取原始canvas尺寸
      const origWidth = mainCanvas.width;
      const origHeight = mainCanvas.height;

      // 创建导出用的canvas
      const exportCanvas = document.createElement('canvas');
      const exportCtx = exportCanvas.getContext('2d');

      if (!exportCtx) {
        message.error('无法创建导出画布');
        return;
      }

      // 填充白色背景
      exportCanvas.width = origWidth;
      exportCanvas.height = origHeight;
      exportCtx.fillStyle = '#ffffff';
      exportCtx.fillRect(0, 0, exportCanvas.width, exportCanvas.height);

      // 将所有G6 canvas层绘制到导出canvas上
      canvasList.forEach((canvas: Element) => {
        const htmlCanvas = canvas as HTMLCanvasElement;
        try {
          exportCtx.drawImage(htmlCanvas, 0, 0);
        } catch { /* ignore */ }
      });

      // 绘制图例
      const legendY = 20;
      const legendX = exportCanvas.width - 250;
      exportCtx.fillStyle = 'rgba(255,255,255,0.95)';
      exportCtx.strokeStyle = '#e0e0e0';
      exportCtx.lineWidth = 1;
      // 绘制圆角矩形（兼容性写法）
      const legendWidth = 240;
      const legendHeight = 40;
      const radius = 6;
      exportCtx.beginPath();
      exportCtx.moveTo(legendX - 10 + radius, legendY - 10);
      exportCtx.lineTo(legendX - 10 + legendWidth - radius, legendY - 10);
      exportCtx.arcTo(legendX - 10 + legendWidth, legendY - 10, legendX - 10 + legendWidth, legendY - 10 + radius, radius);
      exportCtx.lineTo(legendX - 10 + legendWidth, legendY - 10 + legendHeight - radius);
      exportCtx.arcTo(legendX - 10 + legendWidth, legendY - 10 + legendHeight, legendX - 10 + legendWidth - radius, legendY - 10 + legendHeight, radius);
      exportCtx.lineTo(legendX - 10 + radius, legendY - 10 + legendHeight);
      exportCtx.arcTo(legendX - 10, legendY - 10 + legendHeight, legendX - 10, legendY - 10 + legendHeight - radius, radius);
      exportCtx.lineTo(legendX - 10, legendY - 10 + radius);
      exportCtx.arcTo(legendX - 10, legendY - 10, legendX - 10 + radius, legendY - 10, radius);
      exportCtx.closePath();
      exportCtx.fill();
      exportCtx.stroke();

      exportCtx.font = '12px Arial';
      exportCtx.fillStyle = '#555';
      exportCtx.textBaseline = 'middle';

      // 对象图例
      exportCtx.beginPath();
      exportCtx.arc(legendX + 7, legendY + 10, 6, 0, Math.PI * 2);
      exportCtx.fillStyle = '#ffffff';
      exportCtx.fill();
      exportCtx.strokeStyle = '#1677ff';
      exportCtx.lineWidth = 2;
      exportCtx.stroke();
      exportCtx.fillStyle = '#555';
      exportCtx.fillText('对象', legendX + 20, legendY + 10);

      // 对象关系图例
      const lineX1 = legendX + 70;
      const lineX2 = legendX + 95;
      exportCtx.beginPath();
      exportCtx.moveTo(lineX1, legendY + 10);
      exportCtx.lineTo(lineX2 - 5, legendY + 10);
      exportCtx.strokeStyle = '#666';
      exportCtx.lineWidth = 1.5;
      exportCtx.stroke();
      // 箭头
      exportCtx.beginPath();
      exportCtx.moveTo(lineX2, legendY + 10);
      exportCtx.lineTo(lineX2 - 6, legendY + 6);
      exportCtx.lineTo(lineX2 - 6, legendY + 14);
      exportCtx.closePath();
      exportCtx.fillStyle = '#666';
      exportCtx.fill();
      exportCtx.fillStyle = '#555';
      exportCtx.fillText('对象关系', lineX2 + 5, legendY + 10);

      // 继承图例
      const dashX1 = legendX + 165;
      const dashX2 = legendX + 190;
      exportCtx.beginPath();
      exportCtx.setLineDash([4, 3]);
      exportCtx.moveTo(dashX1, legendY + 10);
      exportCtx.lineTo(dashX2, legendY + 10);
      exportCtx.strokeStyle = '#888';
      exportCtx.lineWidth = 1.2;
      exportCtx.stroke();
      exportCtx.setLineDash([]);
      exportCtx.fillStyle = '#555';
      exportCtx.fillText('继承', dashX2 + 5, legendY + 10);

      // 导出为JPG
      const dataUrl = exportCanvas.toDataURL('image/jpeg', 0.95);

      // 创建下载链接
      const link = document.createElement('a');
      link.download = `本体视图_${new Date().toISOString().slice(0, 10)}.jpg`;
      link.href = dataUrl;
      document.body.appendChild(link);
      link.click();
      document.body.removeChild(link);

      message.success({ content: '导出成功', key: 'exportGraph' });
    } catch (e: any) {
      console.error('导出失败:', e);
      message.error({ content: '导出失败: ' + (e.message || '未知错误'), key: 'exportGraph' });
    }
  }, []);

  // 导出思维导图为JPG图片（白色背景，包含图例）
  const handleExportProtegeMindmap = useCallback(async () => {
    const graph = protegeGraphInstRef.current;
    const container = protegeGraphRef.current;
    if (!graph || !container) {
      message.warning('请先加载本体视图');
      return;
    }

    try {
      message.loading({ content: '正在导出思维导图...', key: 'exportMindmap' });

      // 切换到思维导图模式
      const originalMode = protegeViewMode;
      setProtegeViewMode('mindmap');

      // 等待重新渲染
      await new Promise(resolve => setTimeout(resolve, 300));

      // 重新获取graph实例（可能已经更新）
      const currentGraph = protegeGraphInstRef.current;

      // 先让图形自适应视图，确保所有内容可见
      try {
        currentGraph?.fitView(40);
      } catch { /* ignore */ }

      // 等待一帧确保渲染完成
      await new Promise(resolve => setTimeout(resolve, 100));

      // 获取G6渲染的canvas
      const canvasList = container.querySelectorAll('canvas');
      if (!canvasList || canvasList.length === 0) {
        message.error('无法获取画布元素');
        return;
      }

      // 找到主canvas（通常是最大的那个）
      let mainCanvas: HTMLCanvasElement | null = null;
      let maxArea = 0;
      canvasList.forEach((canvas: Element) => {
        const htmlCanvas = canvas as HTMLCanvasElement;
        const area = htmlCanvas.width * htmlCanvas.height;
        if (area > maxArea) {
          maxArea = area;
          mainCanvas = htmlCanvas;
        }
      });

      if (!mainCanvas) {
        message.error('无法获取主画布');
        return;
      }

      // 获取原始canvas尺寸
      const origWidth = mainCanvas.width;
      const origHeight = mainCanvas.height;

      // 创建导出用的canvas
      const exportCanvas = document.createElement('canvas');
      const exportCtx = exportCanvas.getContext('2d');

      if (!exportCtx) {
        message.error('无法创建导出画布');
        return;
      }

      // 填充白色背景
      exportCanvas.width = origWidth;
      exportCanvas.height = origHeight;
      exportCtx.fillStyle = '#ffffff';
      exportCtx.fillRect(0, 0, exportCanvas.width, exportCanvas.height);

      // 将所有G6 canvas层绘制到导出canvas上
      canvasList.forEach((canvas: Element) => {
        const htmlCanvas = canvas as HTMLCanvasElement;
        try {
          exportCtx.drawImage(htmlCanvas, 0, 0);
        } catch { /* ignore */ }
      });

      // 绘制图例
      const legendY = 20;
      const legendX = exportCanvas.width - 250;
      exportCtx.fillStyle = 'rgba(255,255,255,0.95)';
      exportCtx.strokeStyle = '#e0e0e0';
      exportCtx.lineWidth = 1;
      // 绘制圆角矩形（兼容性写法）
      const legendWidth = 240;
      const legendHeight = 40;
      const radius = 6;
      exportCtx.beginPath();
      exportCtx.moveTo(legendX - 10 + radius, legendY - 10);
      exportCtx.lineTo(legendX - 10 + legendWidth - radius, legendY - 10);
      exportCtx.arcTo(legendX - 10 + legendWidth, legendY - 10, legendX - 10 + legendWidth, legendY - 10 + radius, radius);
      exportCtx.lineTo(legendX - 10 + legendWidth, legendY - 10 + legendHeight - radius);
      exportCtx.arcTo(legendX - 10 + legendWidth, legendY - 10 + legendHeight, legendX - 10 + legendWidth - radius, legendY - 10 + legendHeight, radius);
      exportCtx.lineTo(legendX - 10 + radius, legendY - 10 + legendHeight);
      exportCtx.arcTo(legendX - 10, legendY - 10 + legendHeight, legendX - 10, legendY - 10 + legendHeight - radius, radius);
      exportCtx.lineTo(legendX - 10, legendY - 10 + radius);
      exportCtx.arcTo(legendX - 10, legendY - 10, legendX - 10 + radius, legendY - 10, radius);
      exportCtx.closePath();
      exportCtx.fill();
      exportCtx.stroke();

      exportCtx.font = '12px Arial';
      exportCtx.fillStyle = '#555';
      exportCtx.textBaseline = 'middle';

      // 对象图例
      exportCtx.beginPath();
      exportCtx.arc(legendX + 7, legendY + 10, 6, 0, Math.PI * 2);
      exportCtx.fillStyle = '#ffffff';
      exportCtx.fill();
      exportCtx.strokeStyle = '#1677ff';
      exportCtx.lineWidth = 2;
      exportCtx.stroke();
      exportCtx.fillStyle = '#555';
      exportCtx.fillText('对象', legendX + 20, legendY + 10);

      // 对象关系图例
      const lineX1 = legendX + 70;
      const lineX2 = legendX + 95;
      exportCtx.beginPath();
      exportCtx.moveTo(lineX1, legendY + 10);
      exportCtx.lineTo(lineX2 - 5, legendY + 10);
      exportCtx.strokeStyle = '#666';
      exportCtx.lineWidth = 1.5;
      exportCtx.stroke();
      // 箭头
      exportCtx.beginPath();
      exportCtx.moveTo(lineX2, legendY + 10);
      exportCtx.lineTo(lineX2 - 6, legendY + 6);
      exportCtx.lineTo(lineX2 - 6, legendY + 14);
      exportCtx.closePath();
      exportCtx.fillStyle = '#666';
      exportCtx.fill();
      exportCtx.fillStyle = '#555';
      exportCtx.fillText('对象关系', lineX2 + 5, legendY + 10);

      // 继承图例
      const dashX1 = legendX + 165;
      const dashX2 = legendX + 190;
      exportCtx.beginPath();
      exportCtx.setLineDash([4, 3]);
      exportCtx.moveTo(dashX1, legendY + 10);
      exportCtx.lineTo(dashX2, legendY + 10);
      exportCtx.strokeStyle = '#888';
      exportCtx.lineWidth = 1.2;
      exportCtx.stroke();
      exportCtx.setLineDash([]);
      exportCtx.fillStyle = '#555';
      exportCtx.fillText('继承', dashX2 + 5, legendY + 10);

      // 导出为JPG
      const dataUrl = exportCanvas.toDataURL('image/jpeg', 0.95);

      // 创建下载链接
      const link = document.createElement('a');
      link.download = `思维导图_${new Date().toISOString().slice(0, 10)}.jpg`;
      link.href = dataUrl;
      document.body.appendChild(link);
      link.click();
      document.body.removeChild(link);

      // 恢复原来的视图模式
      if (originalMode !== 'mindmap') {
        setProtegeViewMode(originalMode);
      }

      message.success({ content: '导出成功', key: 'exportMindmap' });
    } catch (e: any) {
      console.error('导出失败:', e);
      message.error({ content: '导出失败: ' + (e.message || '未知错误'), key: 'exportMindmap' });
    }
  }, [protegeViewMode]);

  // ===== 业务规则 CRUD =====
  const handleAddRule = () => {
    ruleForm.resetFields();
    ruleForm.setFieldsValue({
      ontologyId: validateTarget?.id,
      type: 'CONDITION',
      priority: 'MEDIUM',
      confidence: 1.0,
      source: '人工',
      status: 'DRAFT',
    });
    setAddRuleModalVisible(true);
  };

  const handleSaveAddRule = async () => {
    if (!validateTarget) return;
    try {
      const values = await ruleForm.validateFields();
      setRuleSaving(true);
      await createRule({ ...values, ontologyId: validateTarget.id });
      message.success('规则创建成功');
      setAddRuleModalVisible(false);
      await loadProtegeData();
    } catch (e: any) {
      if (e.errorFields) return;
      message.error('创建失败: ' + (e.message || '未知错误'));
    } finally {
      setRuleSaving(false);
    }
  };

  // ===== 数据属性添加 =====
  const handleAddDataProperty = () => {
    dataPropForm.resetFields();
    dataPropForm.setFieldsValue({ range: 'xsd:string' });
    setAddDataPropModalVisible(true);
  };

  const handleSaveAddDataProperty = async () => {
    if (!validateTarget) return;
    try {
      const values = await dataPropForm.validateFields();
      const classId = values.domainClassId;
      const selectedClass = protegeClasses.find((c: any) => c.id === classId || c.iri === classId);
      if (!selectedClass) {
        message.error('未找到对应的类');
        return;
      }
      setDataPropSaving(true);

      // Parse existing propertiesJson and append new entry
      let existingProps: any[] = [];
      if (selectedClass.propertiesJson) {
        try {
          existingProps = typeof selectedClass.propertiesJson === 'string'
            ? JSON.parse(selectedClass.propertiesJson)
            : [...(selectedClass.propertiesJson || [])];
        } catch { /* ignore */ }
      }
      const newProp = {
        iri: values.iri,
        label: values.label,
        range: values.range || 'xsd:string',
        description: values.description || '',
      };
      existingProps.push(newProp);
      await updateObjectType(validateTarget.id, selectedClass.id, {
        propertiesJson: JSON.stringify(existingProps),
      });
      message.success('数据属性添加成功');
      setAddDataPropModalVisible(false);
      await loadProtegeData();
    } catch (e: any) {
      if (e.errorFields) return;
      message.error('添加失败: ' + (e.message || '未知错误'));
    } finally {
      setDataPropSaving(false);
    }
  };

  // ===== 继承类(subClassOf)管理 =====
  const handleAddSubClassOf = () => {
    subClassForm.resetFields();
    setAddSubClassModalVisible(true);
  };

  const handleSaveAddSubClassOf = async () => {
    if (!validateTarget) return;
    try {
      const values = await subClassForm.validateFields();
      const childIri = values.childIri;
      const parentIri = values.parentIri;
      if (!parentIri) {
        message.warning('请选择父类');
        return;
      }
      const selectedClass = protegeClasses.find((c: any) => c.iri === childIri || c.id === childIri);
      if (!selectedClass) {
        message.error('未找到对应的子类');
        return;
      }
      if (selectedClass.parentIri && selectedClass.parentIri !== parentIri) {
        // 已经有父类，确认是否覆盖
        try {
          await new Promise<void>((resolve, reject) => {
            Modal.confirm({
              title: '确认修改继承关系',
              content: `该类已继承自 "${protegeClasses.find((c: any) => c.iri === selectedClass.parentIri)?.label || selectedClass.parentIri}"，是否修改为新的父类？`,
              okText: '确认修改',
              cancelText: '取消',
              onOk: () => resolve(),
              onCancel: () => reject(new Error('cancel')),
            });
          });
        } catch { return; }
      }
      setSubClassSaving(true);
      await updateObjectType(validateTarget.id, selectedClass.id, { parentIri });
      message.success('继承关系添加成功');
      setAddSubClassModalVisible(false);
      await loadProtegeData();
    } catch (e: any) {
      if (e.errorFields) return;
      if (e.message === 'cancel') return;
      message.error('添加失败: ' + (e.message || '未知错误'));
    } finally {
      setSubClassSaving(false);
    }
  };

  const handleDeleteSubClassOf = async (record: any) => {
    if (!validateTarget) return;
    try {
      const selectedClass = protegeClasses.find((c: any) => c.iri === record.childIri || c.id === record.childIri);
      if (!selectedClass) {
        message.error('未找到对应的类');
        return;
      }
      await new Promise<void>((resolve, reject) => {
        Modal.confirm({
          title: '确认删除继承关系',
          content: `确定要删除 "${record.childLabel}" 到 "${record.parentLabel}" 的继承关系吗？`,
          okText: '确认删除',
          cancelText: '取消',
          okButtonProps: { danger: true },
          onOk: () => resolve(),
          onCancel: () => reject(new Error('cancel')),
        });
      });
      await updateObjectType(validateTarget.id, selectedClass.id, { parentIri: '' });
      message.success('继承关系已删除');
      await loadProtegeData();
    } catch (e: any) {
      if (e.message === 'cancel') return;
      message.error('删除失败: ' + (e.message || '未知错误'));
    }
  };

  const handleEditRule = (rule: any) => {
    setSelectedRule(rule);
    ruleForm.setFieldsValue({
      name: rule.name || '',
      type: rule.type || 'CONDITION',
      priority: rule.priority || 'MEDIUM',
      conditionJson: rule.conditionJson || '',
      actionJson: rule.actionJson || '',
      swrlRule: rule.swrlRule || '',
      source: rule.source || '人工',
      confidence: rule.confidence ?? 1.0,
    });
    setEditRuleModalVisible(true);
  };

  const handleSaveEditRule = async () => {
    if (!selectedRule) return;
    try {
      const values = await ruleForm.validateFields();
      setRuleSaving(true);
      await updateRule(selectedRule.id, values);
      message.success('规则更新成功');
      setEditRuleModalVisible(false);
      setSelectedRule(null);
      await loadProtegeData();
    } catch (e: any) {
      if (e.errorFields) return;
      message.error('更新失败: ' + (e.message || '未知错误'));
    } finally {
      setRuleSaving(false);
    }
  };

  const handleDeleteRule = async (id: string) => {
    try {
      await deleteRule(id);
      message.success('规则已删除');
      await loadProtegeData();
    } catch (e: any) {
      message.error('删除失败: ' + (e.message || '未知错误'));
    }
  };

  const handleToggleRuleStatus = async (rule: any) => {
    try {
      if (rule.status === 'ACTIVE') {
        await deactivateRule(rule.id);
        message.success('规则已停用');
      } else {
        await activateRule(rule.id);
        message.success('规则已激活');
      }
      await loadProtegeData();
    } catch (e: any) {
      message.error('操作失败: ' + (e.message || '未知错误'));
    }
  };

  const handleRunValidate = async () => {
    if (!validateTarget) return;
    setValidateLoading(true);
    setValidateResult(null);
    try {
      const result = await validateOntology(validateTarget.id);
      setValidateResult(result);
    } catch (e: any) {
      message.error('校验失败: ' + (e.message || '未知错误'));
    } finally {
      setValidateLoading(false);
    }
  };

  const handleHermitReason = async () => {
    if (!validateTarget) return;
    setHermitLoading(true);
    setHermitResult(null);
    try {
      const result = await hermitReason(validateTarget.id);
      if (!result) {
        setHermitResult({ error: true, message: '后端返回数据为空' });
        message.error('HermiT 推理失败: 后端返回数据为空');
        return;
      }
      // 确保 result 是对象而不是字符串
      if (typeof result === 'string') {
        setHermitResult({ error: true, message: result });
        return;
      }
      console.log('[HermiT] 推理结果:', result);
      setHermitResult(result);
    } catch (e: any) {
      setHermitResult({ error: true, message: e.message || '推理失败' });
      message.error('HermiT 推理失败: ' + (e.message || '未知错误'));
    } finally {
      setHermitLoading(false);
    }
  };

  const handlePelletReason = async () => {
    if (!validateTarget) return;
    setPelletLoading(true);
    setPelletResult(null);
    try {
      const result = await pelletReason(validateTarget.id);
      if (!result) {
        setPelletResult({ error: true, message: '后端返回数据为空' });
        message.error('Pellet 推理失败: 后端返回数据为空');
        return;
      }
      if (typeof result === 'string') {
        setPelletResult({ error: true, message: result });
        return;
      }
      console.log('[Pellet] 推理结果:', result);
      setPelletResult(result);
    } catch (e: any) {
      setPelletResult({ error: true, message: e.message || '推理失败' });
      message.error('Pellet 推理失败: ' + (e.message || '未知错误'));
    } finally {
      setPelletLoading(false);
    }
  };

  const handleInstantiate = async () => {
    if (!validateTarget) return;
    try {
      const result = await instantiateOntology(validateTarget.id);
      setInstantiateResult(result);
      if (result.success) {
        message.success('本体实例化成功，可进行 SPARQL 查询验证');
      } else {
        message.warning('实例化失败: ' + result.message);
      }
    } catch (e: any) {
      setInstantiateResult({ success: false, message: e.message || '未知错误' });
      message.error('实例化失败: ' + (e.message || '未知错误'));
    }
  };

  const handleRunSparql = async () => {
    if (!validateTarget || !sparqlQuery.trim()) {
      message.warning('请输入 SPARQL 查询语句');
      return;
    }
    setSparqlLoading(true);
    setSparqlResult(null);
    try {
      const result = await executeSparqlQuery(validateTarget.id, sparqlQuery);
      setSparqlResult(result);
    } catch (e: any) {
      setSparqlResult({ error: true, message: e.message || '查询失败' });
      message.error('SPARQL 查询失败');
    } finally {
      setSparqlLoading(false);
    }
  };

  const handleExportForProtege = async () => {
    if (!validateTarget) return;
    try {
      const blob = await exportOntology(validateTarget.id);
      if (!blob || !(blob instanceof Blob) || blob.size === 0) {
        message.error('导出失败：TTL 文件内容为空');
        return;
      }
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `${validateTarget.name || 'ontology'}_v${validateTarget.version}.ttl`;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
      message.success('TTL 文件已导出，可直接用 Protégé 打开进行精修');
    } catch (e: any) {
      message.error('导出失败: ' + (e.message || '未知错误'));
    }
  };

  const handleSaveTtl = async () => {
    if (!validateTarget) return;
    setProtegeSaving(true);
    try {
      await regenerateTtl(validateTarget.id);
      message.success('TTL 文件已从当前精修数据重新生成并保存');
    } catch (e: any) {
      message.error('保存 TTL 失败: ' + (e.message || '未知错误'));
    } finally {
      setProtegeSaving(false);
    }
  };

  // ===== 删除本体 =====
  const handleDelete = async (version: OntologyVersion) => {
    try {
      await deleteOntology(version.id);
      message.success('删除成功');
      if (selectedVersionId === version.id) {
        setSelectedVersionId('');
      }
      await loadAllVersions();
    } catch {
      message.error('删除失败');
    }
  };

  // ===== 图谱可视化 =====
  const renderGraphViz = useCallback(async (classes: any[], properties: any[]) => {
    if (!graphContainerRef.current) return;
    if (graphRef.current) {
      graphRef.current.destroy();
      graphRef.current = null;
    }
    if (classes.length === 0 && properties.length === 0) return;

    try {
      const { Graph: G6Graph } = await import('@antv/g6');
      const hasInheritance = classes.some((c: any) => c.parentIri);

      const classColorMap: Record<string, string> = {};
      classes.forEach((cls: any, i: number) => {
        classColorMap[cls.iri || cls.id] = NODE_COLORS[i % NODE_COLORS.length];
      });

      const isMindmap = browseViewMode === 'mindmap';

      // 构建节点
      const nodes: any[] = classes.map((cls: any, i: number) => {
        const label = cls.label || cls.iri?.split('/').pop() || `Class${i}`;
        const color = NODE_COLORS[i % NODE_COLORS.length];
        const isRoot = !cls.parentIri;

        if (isMindmap) {
          const nodeSize = isRoot ? 56 : 40;
          return {
            id: cls.iri || cls.id || `class-${i}`,
            label,
            data: { ...cls, colorIndex: i, color },
            style: {
              fill: '#fff',
              stroke: color,
              lineWidth: 2.5,
              shadowColor: 'rgba(0,0,0,0.08)',
              shadowBlur: 8,
              labelText: label,
              labelFill: '#333',
              labelFontSize: isRoot ? 12 : 11,
              labelFontWeight: 'normal',
              labelLineHeight: 14,
              labelWordWrap: true,
              size: nodeSize,
            },
            type: 'circle',
          };
        }

        // 图形模式
        const nodeSize = isRoot ? 50 : 36;
        return {
          id: cls.iri || cls.id || `class-${i}`,
          label,
          data: { ...cls, colorIndex: i },
          style: {
            fill: '#fff',
            stroke: color,
            lineWidth: isRoot ? 2.5 : 1.5,
            shadowColor: 'rgba(0,0,0,0.08)',
            shadowBlur: 6,
            labelText: label,
            labelFill: '#1a1a1a',
            labelFontSize: isRoot ? 14 : 12,
            labelFontWeight: isRoot ? 700 : 500,
            labelPlacement: 'center' as const,
            size: nodeSize,
          },
          type: 'circle',
        };
      });

      // 构建边：对象属性 + 继承关系
      const edges: any[] = [];

      properties.forEach((prop: any, i: number) => {
        const sourceLabel = prop.sourceType || prop.domain;
        const targetLabel = prop.targetType || prop.range;
        if (!sourceLabel || !targetLabel) return;
        const sourceNode = classes.find((c: any) => c.label === sourceLabel || c.iri === sourceLabel);
        const targetNode = classes.find((c: any) => c.label === targetLabel || c.iri === targetLabel);
        if (!sourceNode || !targetNode) return;
        const edgeColor = classColorMap[sourceNode.iri || sourceNode.id] || '#666';
        edges.push({
          id: `edge-${i}-${prop.id || i}`,
          source: sourceNode.iri || sourceNode.id,
          target: targetNode.iri || targetNode.id,
          label: prop.label || prop.iri?.split('/').pop() || '',
          data: { ...prop },
          style: {
            stroke: edgeColor,
            lineWidth: isMindmap ? 1 : 1.5,
            opacity: isMindmap ? 0.4 : 0.7,
            endArrow: true,
            endArrowFill: edgeColor,
            endArrowSize: 6,
            labelText: isMindmap ? '' : (prop.label || prop.iri?.split('/').pop() || ''),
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

      // 继承边
      classes.forEach((cls: any, i: number) => {
        if (cls.parentIri) {
          const parentNode = classes.find((c: any) => c.iri === cls.parentIri || c.label === cls.parentIri);
          if (parentNode && (parentNode.iri || parentNode.id) !== (cls.iri || cls.id)) {
            if (isMindmap) {
              const childColor = NODE_COLORS[i % NODE_COLORS.length];
              edges.push({
                id: `inherit-${i}`,
                source: parentNode.iri || parentNode.id,
                target: cls.iri || cls.id,
                data: { isInherit: true },
                type: 'cubic-horizontal',
                style: {
                  stroke: childColor,
                  lineWidth: 2,
                  opacity: 0.6,
                  endArrow: false,
                },
              });
            } else {
              edges.push({
                id: `inherit-${i}`,
                source: cls.iri || cls.id,
                target: parentNode.iri || parentNode.id,
                data: { isInherit: true },
                type: 'line',
                style: {
                  stroke: '#888',
                  lineWidth: 1.2,
                  lineDash: [6, 4],
                  opacity: 0.6,
                  endArrow: true,
                  endArrowSize: 10,
                  endArrowFill: '#fff',
                  endArrowStroke: '#888',
                  labelText: '',
                },
              });
            }
          }
        }
      });

      const container = graphContainerRef.current;
      if (!container) return;

      let layoutConfig: any;
      if (isMindmap) {
        if (hasInheritance) {
          layoutConfig = {
            type: 'dagre',
            rankdir: 'LR',
            nodesep: 50,
            ranksep: 100,
            preventOverlap: true,
          };
        } else {
          layoutConfig = {
            type: 'radial',
            unitRadius: 80,
            maxIteration: 1000,
            preventOverlap: true,
            nodeSpacing: 40,
          };
        }
      } else {
        layoutConfig = hasInheritance
          ? { type: 'dagre', rankdir: 'TB', nodesep: 40, ranksep: 80, preventOverlap: true }
          : { type: 'force', preventOverlap: true, nodeSpacing: 50, linkDistance: 200, nodeStrength: -300, edgeStrength: 50, collideStrength: 0.8 };
      }

      // 获取外层滚动容器
      const scrollContainer = container.parentElement;
      const containerWidth = scrollContainer?.offsetWidth || 800;
      const containerHeight = scrollContainer?.offsetHeight || 600;

      // 计算内容边界
      const minCanvasSize = 800;
      const nodeSizeFactor = isMindmap ? 80 : 60;
      const estimatedSize = Math.max(minCanvasSize, Math.sqrt(nodes.length) * nodeSizeFactor * 2);

      // 初始画布尺寸
      const initialWidth = Math.max(containerWidth, estimatedSize);
      const initialHeight = Math.max(containerHeight, estimatedSize);

      // 初始画布尺寸设为容器尺寸
      const graph: any = new G6Graph({
        container,
        width: initialWidth,
        height: initialHeight,
        data: { nodes, edges },
        layout: layoutConfig,
        node: {
          style: {
            labelText: (d: any) => d.label || '',
            labelPlacement: 'center',
            cursor: 'move',
          },
          state: {
            selected: { lineWidth: 3, shadowBlur: 12, shadowColor: 'rgba(22,119,255,0.4)' },
            hover: { lineWidth: 3, shadowBlur: 12, shadowColor: 'rgba(22,119,255,0.3)' },
          },
        },
        edge: {
          type: isMindmap ? 'cubic-horizontal' : 'line',
          style: { endArrow: true, cursor: 'pointer' },
          state: {
            selected: { lineWidth: 3, stroke: '#1677ff' },
            hover: { lineWidth: 2, stroke: '#1677ff' },
          },
        },
        behaviors: [
          'drag-canvas',
          'zoom-canvas',
          {
            type: 'drag-element',
            key: 'drag-element',
            enable: (evt: any) => evt.targetType === 'node',
          },
          'click-select',
        ],
        plugins: [
          {
            type: 'tooltip',
            key: 'tooltip',
            enterable: true,
            getContent: (evt: any, items: any[]) => {
              const { targetType } = evt;
              if (!items || items.length === 0) return '';

              const item = items[0];

              // 边的tooltip
              if (targetType === 'edge') {
                const edgeId = item.id || '';

                if (edgeId.startsWith('inherit-')) {
                  // 继承线
                  const result: string[] = ['<b style="color:#888">继承关系</b>'];
                  const sourceId = item.source;
                  const targetId = item.target;
                  const sourceClass = classes.find((c: any) => c.iri === sourceId || c.id === sourceId);
                  const targetClass = classes.find((c: any) => c.iri === targetId || c.id === targetId);
                  const sourceLabel = sourceClass?.label || sourceId?.split('/').pop() || '';
                  const targetLabel = targetClass?.label || targetId?.split('/').pop() || '';
                  result.push(`<span>${sourceLabel} 继承自 ${targetLabel}</span>`);
                  return `<div style="padding:8px 12px;font-size:12px;line-height:1.8">${result.join('<br/>')}</div>`;
                }

                // 对象属性关系线
                const d = item.data || {};
                const result: string[] = [];
                if (d.label) result.push(`<b>${d.label}</b>`);
                if (d.sourceType && d.targetType) result.push(`<span style="color:#888">${d.sourceType} → ${d.targetType}</span>`);
                if (d.iri) result.push(`<span style="color:#999">IRI: ${d.iri}</span>`);
                if (d.description) result.push(d.description);
                if (result.length === 0) result.push('<span style="color:#888">对象属性关系</span>');
                return `<div style="padding:8px 12px;font-size:12px;line-height:1.8">${result.join('<br/>')}</div>`;
              }

              // 节点tooltip
              if (targetType === 'node') {
                const d = item.data || {};
                const result: string[] = [];
                const label = d.label || item.label;
                if (label) result.push(`<b>${label}</b>`);
                if (d.iri) result.push(`<span style="color:#999">IRI: ${d.iri}</span>`);
                if (d.description) result.push(d.description);
                if (result.length === 0) result.push('<span style="color:#888">对象类型</span>');
                return `<div style="padding:8px 12px;font-size:12px;line-height:1.8">${result.join('<br/>')}</div>`;
              }

              return '';
            },
          },
        ],
      });

      graph.render();

      // 渲染后根据实际内容边界更新画布尺寸
      const updateCanvasSize = (zoomLevel: number = 1) => {
        try {
          const bounds = graph.getBounds();
          if (bounds) {
            const padding = 80;
            const contentWidth = bounds.max[0] - bounds.min[0] + padding * 2;
            const contentHeight = bounds.max[1] - bounds.min[1] + padding * 2;

            // 计算缩放后的实际尺寸，但不小于容器尺寸
            const actualWidth = Math.max(containerWidth, contentWidth * zoomLevel);
            const actualHeight = Math.max(containerHeight, contentHeight * zoomLevel);

            // 更新画布和容器尺寸
            graph.setSize(actualWidth, actualHeight);
            container.style.width = `${actualWidth}px`;
            container.style.height = `${actualHeight}px`;
          }
        } catch { /* ignore */ }
      };

      // 初始更新尺寸
      setTimeout(() => updateCanvasSize(1), 100);

      // 监听布局完成后更新尺寸
      graph.on('afterlayout', () => updateCanvasSize(1));

      graphRef.current = graph;
    } catch (e) {
      console.error('G6 初始化失败:', e);
    }
  }, [browseViewMode]);

  // 用 ref 持有最新的 renderGraphViz，避免 loadGraphData 因 view mode 变化而重建
  const renderGraphVizRef = useRef(renderGraphViz);
  renderGraphVizRef.current = renderGraphViz;

  const loadGraphData = useCallback(async (ontologyId: string) => {
    if (!ontologyId) return;
    setGraphLoading(true);
    try {
      const [classes, properties] = await Promise.all([
        getObjectTypes(ontologyId),
        getLinkTypes(ontologyId),
      ]);
      setBrowseClasses(classes || []);
      setBrowseProperties(properties || []);
      // 不在此处直接调用 renderGraphViz，因为 graphLoading=true 时画布 DOM 被卸载
      // 由下方 useEffect 在 browseClasses 更新且画布挂载后触发渲染
    } catch (e: any) {
      console.error('加载本体数据失败:', e);
      message.error('加载本体数据失败');
    } finally {
      setGraphLoading(false);
    }
  }, []);

  useEffect(() => {
    if (selectedVersionId) {
      loadGraphData(selectedVersionId);
    }
  }, [selectedVersionId, loadGraphData]);

  // 数据加载完成或切换视图模式时重新渲染（此时 graphLoading=false，画布已挂载）
  useEffect(() => {
    if (browseClasses.length > 0 && graphContainerRef.current) {
      renderGraphViz(browseClasses, browseProperties);
    }
  }, [browseClasses, browseViewMode, renderGraphViz]);

  useEffect(() => {
    const handleResize = () => {
      // 窗口大小变化时重新渲染图谱以重新计算画布尺寸
      if (browseClasses.length > 0 && graphContainerRef.current) {
        renderGraphVizRef.current(browseClasses, browseProperties);
      }
    };
    window.addEventListener('resize', handleResize);
    return () => window.removeEventListener('resize', handleResize);
  }, [browseClasses, browseProperties]);

  // 按名称分组版本
  const groupedVersions: Record<string, OntologyVersion[]> = {};
  allVersions.forEach(v => {
    if (!groupedVersions[v.name]) groupedVersions[v.name] = [];
    groupedVersions[v.name].push(v);
  });
  const ontologyNames = Object.keys(groupedVersions).sort();
  const selectedVersion = allVersions.find(v => v.id === selectedVersionId);

  return (
    <div>
      <Title level={4}>本体模型管理</Title>
      <Text type="secondary">
        支持 Markdown 自动提取本体模型（W3C OWL2），多版本管理和本体可视化。
      </Text>

      {/* Markdown自动提取本体模型 */}
      <Card size="small" style={{ marginTop: 16 }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 16, flexWrap: 'wrap' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <ThunderboltOutlined style={{ color: '#1677ff', fontSize: 16 }} />
            <Text strong style={{ whiteSpace: 'nowrap' }}>本体提取:</Text>
          </div>
          <Button
            type="primary"
            icon={<ThunderboltOutlined />}
            onClick={handleOpenExtractModal}
          >
            Markdown自动提取本体模型
          </Button>
          <Button
            icon={<PlusOutlined />}
            onClick={handleOpenImportTtlModal}
          >
            直接导入TTL本体文件
          </Button>
        </div>
      </Card>

      {/* Markdown自动提取本体模型对话框 */}
      <Modal
        open={extractModalVisible}
        title={
          <Space>
            <ThunderboltOutlined />
            <span>Markdown自动提取本体模型</span>
            {extractPhase === 'extracting' && <Tag color="processing">提取中...</Tag>}
            {extractPhase === 'done' && <Tag color="success">提取完成</Tag>}
            {extractPhase === 'paused' && <Tag color="warning">已暂停</Tag>}
          </Space>
        }
        width="80%"
        maskClosable={false}
        onCancel={() => {
          if (extractPhase === 'extracting') {
            Modal.confirm({
              title: '确认关闭？',
              content: '提取正在进行中，关闭后当前进度将丢失。',
              onOk: () => {
                if (abortControllerRef.current) abortControllerRef.current.abort();
                setExtractModalVisible(false);
              },
            });
          } else {
            setExtractModalVisible(false);
          }
        }}
        footer={
          <Space>
            {extractPhase === 'config' && (
              <>
                <Button onClick={() => setExtractModalVisible(false)}>取消</Button>
                <Button
                  type="primary"
                  icon={<ThunderboltOutlined />}
                  loading={mdFileLoading}
                  disabled={!selectedFileId || !selectedModelKey || !ontologyName.trim() || !versionName.trim()}
                  onClick={handleStartExtraction}
                >
                  开始提取
                </Button>
              </>
            )}
            {extractPhase === 'extracting' && (
              <Button
                danger
                icon={<PauseCircleOutlined />}
                onClick={handlePauseExtraction}
              >
                暂停
              </Button>
            )}
            {extractPhase === 'paused' && (
              <>
                <Button onClick={() => setExtractModalVisible(false)}>关闭</Button>
                <Button
                  type="primary"
                  icon={<RedoOutlined />}
                  onClick={handleRetryExtraction}
                >
                  重新提取
                </Button>
              </>
            )}
            {extractPhase === 'done' && (
              <>
                <Button onClick={() => setExtractModalVisible(false)}>取消</Button>
                <Button
                  type="primary"
                  icon={<SaveOutlined />}
                  loading={saving}
                  onClick={handleSaveResult}
                >
                  保存为TTL文件
                </Button>
              </>
            )}
          </Space>
        }
      >
        <Space direction="vertical" style={{ width: '100%' }} size={16}>
          {/* 配置区域：文件选择、模型选择、本体名称、版本名称 */}
          <Card size="small" styles={{ body: { background: '#fafafa' } }}>
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 16 }}>
              <div>
                <Text strong>选择要转换的Markdown文件 <span style={{ color: '#ff4d4f' }}>*</span></Text>
                <TreeSelect
                  style={{ width: '100%', marginTop: 4 }}
                  placeholder="从非结构化数据管理中选择Markdown文件"
                  value={selectedFileId || undefined}
                  onChange={setSelectedFileId}
                  loading={mdFileLoading}
                  disabled={extractPhase === 'extracting'}
                  showSearch
                  treeNodeFilterProp="title"
                  notFoundContent={mdFileLoading ? '加载中...' : mdFileList.length === 0 ? '暂无Markdown文件，请先在非结构化数据管理中上传' : '无匹配文件'}
                  treeData={buildMdFileTreeData(mdFileList)}
                  allowClear
                />
              </div>
              <div>
                <Text strong>选择提取模型 <span style={{ color: '#ff4d4f' }}>*</span></Text>
                <Select
                  style={{ width: '100%', marginTop: 4 }}
                  placeholder="选择用于本体提取的 AI 模型"
                  value={selectedModelKey || undefined}
                  onChange={setSelectedModelKey}
                  disabled={extractPhase === 'extracting'}
                  allowClear
                  showSearch
                  optionFilterProp="label"
                  notFoundContent={activeProviders.length === 0 ? '暂无可用模型，请先在模型管理中配置' : '无匹配模型'}
                  options={activeProviders.flatMap(p =>
                    (p.models || []).map(m => ({
                      value: `${p.id}::${m.modelId}`,
                      label: `${m.name} · ${p.name}`,
                    })),
                  )}
                />
              </div>
              <div>
                <Text strong>本体模型名称 <span style={{ color: '#ff4d4f' }}>*</span></Text>
                <Input
                  style={{ marginTop: 4 }}
                  placeholder="定义本体模型名称（相同名称的版本将归为一组）"
                  value={ontologyName}
                  onChange={e => setOntologyName(e.target.value)}
                  disabled={extractPhase === 'extracting'}
                />
              </div>
              <div>
                <Text strong>版本号名称 <span style={{ color: '#ff4d4f' }}>*</span></Text>
                <Input
                  style={{ marginTop: 4 }}
                  placeholder="定义版本号名称，支持中英文/数字/空格/_/-"
                  value={versionName}
                  onChange={e => setVersionName(e.target.value)}
                  maxLength={50}
                  disabled={extractPhase === 'extracting'}
                  status={versionName && !VERSION_NAME_PATTERN.test(versionName) ? 'error' : undefined}
                />
                {versionName && !VERSION_NAME_PATTERN.test(versionName) && (
                  <Text type="danger" style={{ fontSize: 12 }}>版本名称仅支持中英文/数字/空格/_/-，且不超过50个字符</Text>
                )}
              </div>
            </div>
            {/* 自定义提示词区域 */}
            <div style={{ marginTop: 12 }}>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <Text strong>系统提示词 (System Prompt)</Text>
                <Button
                  type="link"
                  size="small"
                  onClick={() => setShowPromptEditor(!showPromptEditor)}
                  disabled={extractPhase === 'extracting'}
                >
                  {showPromptEditor ? '收起' : '展开编辑'}
                </Button>
              </div>
              {showPromptEditor ? (
                <Input.TextArea
                  style={{ marginTop: 4 }}
                  rows={4}
                  value={systemPrompt}
                  onChange={e => setSystemPrompt(e.target.value)}
                  disabled={extractPhase === 'extracting'}
                  placeholder="输入自定义系统提示词，将作为大模型 system prompt 的一部分"
                />
              ) : (
                <div
                  style={{
                    marginTop: 4,
                    padding: '8px 12px',
                    background: '#fff',
                    border: '1px solid #d9d9d9',
                    borderRadius: 6,
                    color: '#666',
                    fontSize: 13,
                    cursor: 'pointer',
                    whiteSpace: 'nowrap',
                    overflow: 'hidden',
                    textOverflow: 'ellipsis',
                  }}
                  onClick={() => setShowPromptEditor(true)}
                >
                  {systemPrompt || '点击展开编辑提示词'}
                </div>
              )}
              {showPromptEditor && (
                <Button
                  size="small"
                  style={{ marginTop: 4 }}
                  onClick={() => setSystemPrompt(DEFAULT_SYSTEM_PROMPT)}
                  disabled={extractPhase === 'extracting'}
                >
                  恢复默认
                </Button>
              )}
            </div>
          </Card>

          {/* 初始提示 */}
          {extractPhase === 'config' && (
            <Alert
              type="info"
              showIcon
              message="请选择要转换的Markdown文件，定义本体模型名称和版本号，选择AI提取模型后，点击「开始提取」按钮。系统将调用大模型对Markdown文件进行TTL转换，生成符合W3C标准的RDF/OWL本体模型文件。"
            />
          )}

          {/* 流式输出区域 */}
          {(extractPhase === 'extracting' || extractPhase === 'done' || extractPhase === 'paused') && (
            <div>
              <div style={{ marginBottom: 8, display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <Text strong>AI模型转换结果</Text>
                {extractPhase === 'done' && extractionResult && (
                  <Tag color="success" style={{ fontSize: 12 }}>
                    提取完成: {(extractionResult.classes || []).length} 个本体类, {(extractionResult.objectProperties || []).length} 个对象属性, {(extractionResult.dataProperties || []).length} 个数据属性, {(extractionResult.rules || []).length} 条规则
                  </Tag>
                )}
                {extractPhase === 'paused' && (
                  <Tag color="warning" style={{ fontSize: 12 }}>提取已暂停</Tag>
                )}
              </div>
              <div style={{
                background: '#1e1e1e',
                color: '#d4d4d4',
                padding: 16,
                borderRadius: 8,
                fontSize: 13,
                lineHeight: 1.7,
                maxHeight: '50vh',
                overflow: 'auto',
                fontFamily: 'Consolas, Monaco, "Courier New", monospace',
                whiteSpace: 'pre-wrap',
                wordBreak: 'break-all',
              }}>
                {streamContent || <span style={{ color: '#888' }}>等待 AI 模型响应...</span>}
                {extractPhase === 'extracting' && <span style={{ borderRight: '2px solid #1677ff', marginLeft: 2 }}>&nbsp;</span>}
                <div ref={streamEndRef} />
              </div>
            </div>
          )}
        </Space>
      </Modal>

      {/* 直接导入TTL本体文件对话框 */}
      <Modal
        open={importTtlModalVisible}
        title={
          <Space>
            <PlusOutlined />
            <span>直接导入TTL本体文件</span>
          </Space>
        }
        width={560}
        maskClosable={false}
        onCancel={() => setImportTtlModalVisible(false)}
        footer={
          <Space>
            <Button onClick={() => setImportTtlModalVisible(false)}>取消</Button>
            <Button
              type="primary"
              icon={<PlusOutlined />}
              loading={importTtlLoading}
              disabled={!importTtlName.trim() || !ttlUploadFile || !importTtlVersionName.trim()}
              onClick={handleImportTtl}
            >
              导入
            </Button>
          </Space>
        }
      >
        <Space direction="vertical" style={{ width: '100%' }} size={16}>
          <Alert
            type="info"
            showIcon
            message="支持上传 .ttl 格式的本体文件，系统将自动解析并创建本体模型记录。"
          />
          <div>
            <Text strong>本体模型名称 <span style={{ color: '#ff4d4f' }}>*</span></Text>
            <Input
              style={{ marginTop: 4 }}
              placeholder="输入本体模型名称（相同名称的版本将归为一组）"
              value={importTtlName}
              onChange={e => setImportTtlName(e.target.value)}
            />
          </div>
          <div>
            <Text strong>版本号名称 <span style={{ color: '#ff4d4f' }}>*</span></Text>
            <Input
              style={{ marginTop: 4 }}
              placeholder="输入版本号名称，支持中英文/数字/空格/_/-"
              value={importTtlVersionName}
              onChange={e => setImportTtlVersionName(e.target.value)}
              maxLength={50}
              status={importTtlVersionName && !VERSION_NAME_PATTERN.test(importTtlVersionName) ? 'error' : undefined}
            />
            {importTtlVersionName && !VERSION_NAME_PATTERN.test(importTtlVersionName) && (
              <Text type="danger" style={{ fontSize: 12 }}>版本名称仅支持中英文/数字/空格/_/-，且不超过50个字符</Text>
            )}
          </div>
          <div>
            <Text strong>选择TTL文件 <span style={{ color: '#ff4d4f' }}>*</span></Text>
            <div style={{ marginTop: 4 }}>
              <Upload
                accept=".ttl"
                maxCount={1}
                beforeUpload={(file) => {
                  if (!file.name.toLowerCase().endsWith('.ttl')) {
                    message.error('仅支持 .ttl 格式文件');
                    return Upload.LIST_IGNORE;
                  }
                  setTtlUploadFile(file);
                  return false; // 阻止自动上传
                }}
                onRemove={() => setTtlUploadFile(null)}
                fileList={ttlUploadFile ? [{
                  uid: '-1',
                  name: ttlUploadFile.name,
                  size: ttlUploadFile.size,
                  status: 'done' as const,
                }] : []}
              >
                <Button icon={<UploadOutlined />}>选择文件</Button>
              </Upload>
            </div>
          </div>
        </Space>
      </Modal>

      {/* ===== 本体模型多版本管理：左右布局 ===== */}
      <div style={{ display: 'flex', gap: 16, marginTop: 16, minHeight: 600 }}>
        {/* 左侧：本体模型列表 */}
        <Card
          title={
            <Space>
              <HistoryOutlined />
              <span>本体模型列表</span>
              <Tag>{ontologyNames.length} 个本体</Tag>
            </Space>
          }
          size="small"
          style={{ width: 360, minWidth: 320, flexShrink: 0 }}
          styles={{ body: { padding: 0, maxHeight: 560, overflow: 'auto' } }}
        >
          {allVersionsLoading ? (
            <div style={{ textAlign: 'center', padding: 40 }}><Spin tip="加载中..."><div style={{ padding: 20 }}>加载中...</div></Spin></div>
          ) : ontologyNames.length === 0 ? (
            <Empty
              description="暂无本体模型"
              image={Empty.PRESENTED_IMAGE_SIMPLE}
              style={{ marginTop: 40 }}
            />
          ) : (
            <div style={{ padding: '4px 0' }}>
              {ontologyNames.map(name => {
                const group = groupedVersions[name];
                return (
                  <div key={name} style={{ borderBottom: '1px solid #f5f5f5' }}>
                    {/* 本体名称标题 */}
                    <div style={{
                      padding: '8px 16px',
                      background: '#fafbfc',
                      fontWeight: 600,
                      fontSize: 13,
                      display: 'flex',
                      alignItems: 'center',
                      gap: 8,
                    }}>
                      <FileTextOutlined style={{ color: '#1677ff' }} />
                      <span style={{ flex: 1, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                        {name}
                      </span>
                      <Tag style={{ fontSize: 11 }}>{group.length} 个版本</Tag>
                    </div>
                    {/* 版本列表 */}
                    {group.map(ver => (
                      <div
                        key={ver.id}
                        onClick={() => setSelectedVersionId(ver.id)}
                        style={{
                          padding: '8px 16px 8px 32px',
                          cursor: 'pointer',
                          background: selectedVersionId === ver.id ? '#e6f4ff' : 'transparent',
                          borderLeft: selectedVersionId === ver.id ? '3px solid #1677ff' : '3px solid transparent',
                          transition: 'all 0.2s',
                          display: 'flex',
                          alignItems: 'center',
                          gap: 8,
                        }}
                        onMouseEnter={e => {
                          if (selectedVersionId !== ver.id) {
                            (e.currentTarget as HTMLDivElement).style.background = '#f9f9f9';
                          }
                        }}
                        onMouseLeave={e => {
                          if (selectedVersionId !== ver.id) {
                            (e.currentTarget as HTMLDivElement).style.background = 'transparent';
                          }
                        }}
                      >
                        <RightOutlined style={{ fontSize: 10, color: '#bbb' }} />
                        <div style={{ flex: 1, minWidth: 0 }}>
                          <div style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                            <Tag color={ver.current ? 'success' : 'default'} style={{ fontSize: 11, margin: 0 }}>
                              v{ver.version}
                            </Tag>
                            {ver.current && <span style={{ color: '#52c41a', fontSize: 11 }}>最新</span>}
                            {ver.versionName && <Text type="secondary" style={{ fontSize: 12 }}>{ver.versionName}</Text>}
                          </div>
                          <div style={{ fontSize: 11, color: '#999', marginTop: 2 }}>
                            {ver.classCount || 0} 个本体类 · {ver.propertyCount || 0} 个属性
                            {ver.updatedAt && ` · ${new Date(ver.updatedAt).toLocaleDateString()}`}
                          </div>
                        </div>
                        <Space size={2}>
                          <Tooltip title="查看 TTL">
                            <Button
                              size="small"
                              type="text"
                              icon={<CodeOutlined style={{ fontSize: 12 }} />}
                              onClick={e => { e.stopPropagation(); handleViewTtl(ver.id); }}
                            />
                          </Tooltip>
                          <Tooltip title="编辑 TTL">
                            <Button
                              size="small"
                              type="text"
                              icon={<EditOutlined style={{ fontSize: 12 }} />}
                              onClick={e => { e.stopPropagation(); handleEditTtl(ver.id); }}
                            />
                          </Tooltip>
                          <Tooltip title="导出 TTL">
                            <Button
                              size="small"
                              type="text"
                              icon={<ExportOutlined style={{ fontSize: 12 }} />}
                              onClick={e => { e.stopPropagation(); handleExportTtl(ver.id, ver.name, ver.version); }}
                            />
                          </Tooltip>
                          <Tooltip title="TTL 校验 & 推理验证">
                            <Button
                              size="small"
                              type="text"
                              style={{ color: '#fa8c16' }}
                              icon={<SafetyCertificateOutlined style={{ fontSize: 12 }} />}
                              onClick={e => { e.stopPropagation(); handleOpenValidate(ver); }}
                            />
                          </Tooltip>
                          <Popconfirm
                            title="确认删除此版本？删除后不可恢复。"
                            onConfirm={e => { e?.stopPropagation(); handleDelete(ver); }}
                          >
                            <Button
                              size="small"
                              type="text"
                              danger
                              icon={<DeleteOutlined style={{ fontSize: 12 }} />}
                              onClick={e => e.stopPropagation()}
                            />
                          </Popconfirm>
                        </Space>
                      </div>
                    ))}
                  </div>
                );
              })}
            </div>
          )}
        </Card>

        {/* 右侧：本体可视化 */}
        <Card
          title={
            <Space>
              <ApartmentOutlined />
              <span>本体模型可视化</span>
              {selectedVersion && (
                <>
                  <Tag color="blue">{selectedVersion.name}</Tag>
                  <Tag>v{selectedVersion.version}</Tag>
                  {selectedVersion.versionName && <Tag>{selectedVersion.versionName}</Tag>}
                </>
              )}
            </Space>
          }
          extra={
            browseClasses.length > 0 ? (
              <Segmented
                size="small"
                value={browseViewMode}
                onChange={(v) => setBrowseViewMode(v as 'graph' | 'mindmap')}
                options={[
                  { label: '本体视图', value: 'graph' },
                  { label: '思维导图', value: 'mindmap' },
                ]}
              />
            ) : undefined
          }
          size="small"
          style={{ flex: 1 }}
          styles={{ body: { padding: 12, position: 'relative' } }}
        >
          {!selectedVersionId ? (
            <div style={{
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              height: '100%',
              minHeight: 520,
            }}>
              <Empty
                description={
                  <span>
                    请从左侧选择一个本体模型版本<br />
                    <Text type="secondary" style={{ fontSize: 12 }}>或导入 Markdown 文件提取新的本体模型</Text>
                  </span>
                }
              >
                <Space>
                  <UnorderedListOutlined style={{ fontSize: 40, color: '#d9d9d9' }} />
                </Space>
              </Empty>
            </div>
          ) : graphLoading ? (
            <div style={{ textAlign: 'center', padding: 80 }}><Spin tip="加载本体数据..." size="large"><div style={{ padding: 20 }}>加载本体数据...</div></Spin></div>
          ) : browseClasses.length === 0 ? (
            <Empty description="该版本暂无本体数据" style={{ marginTop: 60 }} />
          ) : (
            <>
              <div style={{ position: 'relative' }}>
                {/* 图例 */}
                <div style={{
                  position: 'absolute', top: 8, right: 8, zIndex: 10,
                  background: 'rgba(255,255,255,0.92)', borderRadius: 6,
                  padding: '6px 12px', fontSize: 12, display: 'flex', gap: 14, alignItems: 'center',
                  boxShadow: '0 1px 4px rgba(0,0,0,0.1)',
                }}>
                  <span style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
                    <svg width="14" height="14"><circle cx="7" cy="7" r="6" fill="#fff" stroke="#1677ff" strokeWidth="2" /></svg>
                    <span style={{ color: '#555' }}>对象</span>
                  </span>
                  <span style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
                    <svg width="22" height="14"><line x1="2" y1="7" x2="20" y2="7" stroke="#666" strokeWidth="1.5" /><polygon points="18,4 22,7 18,10" fill="#666" /></svg>
                    <span style={{ color: '#555' }}>对象关系</span>
                  </span>
                  <span style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
                    <svg width="22" height="14"><line x1="2" y1="7" x2="20" y2="7" stroke="#888" strokeWidth="1.2" strokeDasharray="4,3" /></svg>
                    <span style={{ color: '#555' }}>继承</span>
                  </span>
                </div>
                <div
                  style={{
                    width: '100%',
                    height: 600,
                    border: '1px solid #f0f0f0',
                    borderRadius: 8,
                    background: 'linear-gradient(145deg, #f8f9fb 0%, #eef1f5 50%, #e8ecf1 100%)',
                    position: 'relative',
                    overflow: 'auto',
                  }}
                >
                  <div
                    ref={graphContainerRef}
                    id="ontology-graph-container-inner"
                    style={{
                      width: '100%',
                      height: '100%',
                    }}
                  />
                </div>
              </div>
              <div style={{ marginTop: 10, display: 'flex', gap: 24, color: '#666', fontSize: 12, alignItems: 'center' }}>
                <Text type="secondary"><NodeIndexOutlined /> 本体类: {browseClasses.length}</Text>
                <Text type="secondary"><LinkOutlined /> 对象属性: {browseProperties.length}</Text>
                <Text type="secondary">版本: v{selectedVersion?.version || '-'}</Text>
                <Text type="secondary" style={{ fontStyle: 'italic', color: '#999' }}>
                  {browseViewMode === 'mindmap' ? '思维导图' : (browseClasses.some((c: any) => c.parentIri) ? '树形布局(继承)' : '力导向布局')}
                </Text>
              </div>
            </>
          )}
        </Card>
      </div>

      {/* TTL 校验 & 推理验证 Modal */}
      <Modal
        open={validateModalVisible}
        title={
          <Space>
            <SafetyCertificateOutlined />
            <span>TTL 校验 & 推理验证</span>
            {validateTarget && (
              <Tag color="blue">{validateTarget.name} v{validateTarget.version}</Tag>
            )}
          </Space>
        }
        width="85%"
        onCancel={() => setValidateModalVisible(false)}
        footer={[
          <Button key="close" onClick={() => setValidateModalVisible(false)}>关闭</Button>,
        ]}
      >
        {validateTarget && (
          <Tabs
            activeKey={validateActiveTab}
            onChange={(key) => {
              setValidateActiveTab(key);
              if (key === 'protege') {
                setProtegeActiveTab('graph');
                loadProtegeData();
              }
            }}
            items={[
              {
                key: 'validate',
                label: (
                  <span>
                    <SafetyCertificateOutlined />
                    五层校验
                  </span>
                ),
                children: (
                  <div>
                    <div style={{ marginBottom: 16 }}>
                      <Alert
                        type="info"
                        showIcon
                        message="基于 OntologyConsistencyChecker 进行五层校验：基础结构、逻辑一致性、HermiT语义推理、IRI唯一性、循环继承检测"
                        style={{ marginBottom: 12 }}
                      />
                      <Button
                        type="primary"
                        icon={<SafetyCertificateOutlined />}
                        loading={validateLoading}
                        onClick={handleRunValidate}
                      >
                        执行校验
                      </Button>
                    </div>

                    {validateLoading && (
                      <div style={{ textAlign: 'center', padding: 40 }}>
                        <Spin size="large" tip="正在执行五层校验..." />
                      </div>
                    )}

                    {validateResult && !validateLoading && (
                      <div>
                        {/* 五层校验流程图 */}
                        <Steps
                          size="small"
                          current={Array.isArray(validateResult.layers) ? validateResult.layers.filter((l: any) => l.passed).length : (validateResult.valid ? 5 : -1)}
                          status={validateResult.valid ? 'finish' : 'error'}
                          items={[
                            { title: '基础结构', description: '名称、标签、IRI完整性', status: getLayerStatus(validateResult, 0) },
                            { title: '逻辑一致性', description: '定义域/值域有效性', status: getLayerStatus(validateResult, 1) },
                            { title: 'HermiT语义推理', description: 'OWL 2 DL 完整一致性检查', status: getLayerStatus(validateResult, 2) },
                            { title: 'IRI唯一性', description: '检测重复IRI', status: getLayerStatus(validateResult, 3) },
                            { title: '循环继承', description: '检测循环依赖', status: getLayerStatus(validateResult, 4) },
                          ]}
                          style={{ marginBottom: 16 }}
                        />

                        {/* 校验结果概览 */}
                        <Descriptions bordered size="small" column={2} style={{ marginBottom: 16 }}>
                          <Descriptions.Item label="本体名称">{validateResult.ontologyName}</Descriptions.Item>
                          <Descriptions.Item label="校验结果">
                            {validateResult.valid ? (
                              <Tag color="success" icon={<CheckCircleOutlined />}>通过</Tag>
                            ) : (
                              <Tag color="error" icon={<CloseCircleOutlined />}>未通过</Tag>
                            )}
                          </Descriptions.Item>
                          <Descriptions.Item label="检查时间">{validateResult.checkedAt ? new Date(validateResult.checkedAt).toLocaleString() : '-'}</Descriptions.Item>
                          <Descriptions.Item label="本体规模">{validateResult.classCount || 0} 类 / {validateResult.propertyCount || 0} 属性</Descriptions.Item>
                          <Descriptions.Item label="错误">{(validateResult.errors || []).length} 项</Descriptions.Item>
                          <Descriptions.Item label="警告">{(validateResult.warnings || []).length} 项</Descriptions.Item>
                        </Descriptions>

                        {/* 分层详细检查结果 */}
                        <div style={{ fontWeight: 600, marginBottom: 8, fontSize: 14 }}>各层检查详情</div>
                        {Array.isArray(validateResult.layers) && validateResult.layers.map((layer: any, layerIdx: number) => (
                          <Card
                            key={layerIdx}
                            size="small"
                            style={{ marginBottom: 12 }}
                            title={
                              <Space>
                                {layer.passed ? (
                                  <CheckCircleOutlined style={{ color: '#52c41a' }} />
                                ) : (
                                  <CloseCircleOutlined style={{ color: '#ff4d4f' }} />
                                )}
                                <span style={{ fontWeight: 600 }}>第{layerIdx + 1}层：{layer.name}</span>
                              </Space>
                            }
                            extra={
                              <Space>
                                {Array.isArray(layer.errors) && layer.errors.length > 0 && (
                                  <Tag color="error">{layer.errors.length} 错误</Tag>
                                )}
                                {Array.isArray(layer.warnings) && layer.warnings.length > 0 && (
                                  <Tag color="warning">{layer.warnings.length} 警告</Tag>
                                )}
                                {!layer.errors?.length && !layer.warnings?.length && (
                                  <Tag color="success">全部通过</Tag>
                                )}
                              </Space>
                            }
                          >
                            <div style={{ color: '#666', marginBottom: 8, fontSize: 13 }}>{layer.description}</div>

                            {/* 详细检查项 */}
                            {Array.isArray(layer.details) && layer.details.length > 0 && (
                              <div style={{ marginBottom: (layer.errors?.length || layer.warnings?.length) ? 12 : 0 }}>
                                <div style={{ fontSize: 12, color: '#999', marginBottom: 4, fontWeight: 600 }}>检查详情：</div>
                                {layer.details.map((detail: string, dIdx: number) => (
                                  <div key={dIdx} style={{
                                    padding: '3px 8px',
                                    marginBottom: 2,
                                    fontSize: 12,
                                    color: '#333',
                                    background: detail.includes('✗') || detail.includes('失败') ? '#fff2f0' : '#f6f8fa',
                                    borderRadius: 3,
                                    lineHeight: '22px',
                                  }}>
                                    {detail.includes('✓') ? <CheckCircleOutlined style={{ color: '#52c41a', marginRight: 6, fontSize: 11 }} /> : null}
                                    {detail.includes('✗') ? <CloseCircleOutlined style={{ color: '#ff4d4f', marginRight: 6, fontSize: 11 }} /> : null}
                                    {!detail.includes('✓') && !detail.includes('✗') ? <span style={{ color: '#1890ff', marginRight: 6 }}>•</span> : null}
                                    {detail}
                                  </div>
                                ))}
                              </div>
                            )}

                            {/* 本层错误 */}
                            {Array.isArray(layer.errors) && layer.errors.length > 0 && (
                              <div style={{ marginBottom: 8 }}>
                                <div style={{ fontSize: 12, color: '#999', marginBottom: 4, fontWeight: 600 }}>错误：</div>
                                {layer.errors.map((err: string, eIdx: number) => (
                                  <div key={eIdx} style={{
                                    padding: '5px 10px',
                                    marginBottom: 3,
                                    background: '#fff2f0',
                                    border: '1px solid #ffccc7',
                                    borderRadius: 4,
                                    fontSize: 12,
                                    color: '#cf1322',
                                  }}>
                                    <CloseCircleOutlined style={{ marginRight: 6 }} />{err}
                                  </div>
                                ))}
                              </div>
                            )}

                            {/* 本层警告 */}
                            {Array.isArray(layer.warnings) && layer.warnings.length > 0 && (
                              <div>
                                <div style={{ fontSize: 12, color: '#999', marginBottom: 4, fontWeight: 600 }}>警告：</div>
                                {layer.warnings.map((warn: string, wIdx: number) => (
                                  <div key={wIdx} style={{
                                    padding: '5px 10px',
                                    marginBottom: 3,
                                    background: '#fff7e6',
                                    border: '1px solid #ffe58f',
                                    borderRadius: 4,
                                    fontSize: 12,
                                    color: '#ad6800',
                                  }}>
                                    <WarningOutlined style={{ marginRight: 6 }} />{warn}
                                  </div>
                                ))}
                              </div>
                            )}
                          </Card>
                        ))}

                        {/* 汇总 */}
                        {validateResult.valid && (!validateResult.errors || validateResult.errors.length === 0) && (!validateResult.warnings || validateResult.warnings.length === 0) && (
                          <Alert type="success" showIcon message="TTL 校验通过，本体结构完整、逻辑一致。" />
                        )}
                        {!validateResult.valid && Array.isArray(validateResult.errors) && validateResult.errors.length > 0 && (
                          <div>
                            <Alert type="error" showIcon
                              message={`校验未通过，共 ${validateResult.errors.length} 个错误需要修复。`}
                              style={{ marginBottom: 12 }} />
                            <Card size="small" title={<span><CloseCircleOutlined style={{ color: '#ff4d4f', marginRight: 6 }} />错误清单与修复建议</span>}
                              extra={
                                <Button
                                  type="primary"
                                  icon={<ToolOutlined />}
                                  onClick={() => {
                                    setSelectedFixIndices(validateResult.errors.map((_: any, i: number) => i));
                                    setSelectedWarningIndices([]);
                                    setAutoFixModalVisible(true);
                                  }}
                                >
                                  自动修复
                                </Button>
                              }
                              style={{ marginBottom: 12 }}>
                              <List
                                size="small"
                                dataSource={validateResult.errors}
                                renderItem={(err: string, idx: number) => {
                                  const parts = err.split('→');
                                  return (
                                    <List.Item style={{ padding: '8px 12px', borderBottom: '1px solid #f0f0f0' }}>
                                      <div style={{ width: '100%' }}>
                                        <div style={{ display: 'flex', alignItems: 'flex-start', gap: 8 }}>
                                          <Tag color="error" style={{ flexShrink: 0, marginTop: 2 }}>#{idx + 1}</Tag>
                                          <div style={{ flex: 1 }}>
                                            <div style={{ color: '#cf1322', fontWeight: 500, fontSize: 13, marginBottom: parts.length > 1 ? 4 : 0 }}>
                                              {parts[0].trim()}
                                            </div>
                                            {parts.length > 1 && (
                                              <div style={{
                                                background: '#f6ffed',
                                                border: '1px solid #b7eb8f',
                                                borderRadius: 4,
                                                padding: '4px 10px',
                                                fontSize: 12,
                                                color: '#389e0d',
                                              }}>
                                                修复建议: {parts.slice(1).join('→').trim()}
                                              </div>
                                            )}
                                          </div>
                                        </div>
                                      </div>
                                    </List.Item>
                                  );
                                }}
                              />
                            </Card>
                          </div>
                        )}

                        {/* 警告清单与修复建议 */}
                        {Array.isArray(validateResult.warnings) && validateResult.warnings.length > 0 && (
                          <div style={{ marginTop: 12 }}>
                            <Alert type="warning" showIcon
                              message={`共 ${validateResult.warnings.length} 个警告，建议处理以优化本体结构。`}
                              style={{ marginBottom: 12 }} />
                            <Card size="small" title={<span><WarningOutlined style={{ color: '#faad14', marginRight: 6 }} />警告清单与修复建议</span>}
                              extra={
                                <Button
                                  type="primary"
                                  ghost
                                  icon={<ToolOutlined />}
                                  onClick={() => {
                                    setSelectedFixIndices([]);
                                    setSelectedWarningIndices(validateResult.warnings.map((_: any, i: number) => i));
                                    setAutoFixModalVisible(true);
                                  }}
                                >
                                  处理警告
                                </Button>
                              }
                              style={{ marginBottom: 12 }}>
                              <List
                                size="small"
                                dataSource={validateResult.warnings}
                                renderItem={(warn: string, idx: number) => {
                                  const parts = warn.split('→');
                                  return (
                                    <List.Item style={{ padding: '8px 12px', borderBottom: '1px solid #f0f0f0' }}>
                                      <div style={{ width: '100%' }}>
                                        <div style={{ display: 'flex', alignItems: 'flex-start', gap: 8 }}>
                                          <Tag color="warning" style={{ flexShrink: 0, marginTop: 2 }}>#{idx + 1}</Tag>
                                          <div style={{ flex: 1 }}>
                                            <div style={{ color: '#ad6800', fontWeight: 500, fontSize: 13, marginBottom: parts.length > 1 ? 4 : 0 }}>
                                              {parts[0].trim()}
                                            </div>
                                            {parts.length > 1 && (
                                              <div style={{
                                                background: '#fffbe6',
                                                border: '1px solid #ffe58f',
                                                borderRadius: 4,
                                                padding: '4px 10px',
                                                fontSize: 12,
                                                color: '#d48806',
                                              }}>
                                                修复建议: {parts.slice(1).join('→').trim()}
                                              </div>
                                            )}
                                          </div>
                                        </div>
                                      </div>
                                    </List.Item>
                                  );
                                }}
                              />
                            </Card>
                          </div>
                        )}

                        {/* 自动修复 Modal */}
                        <Modal
                          title={<span><ToolOutlined style={{ marginRight: 8 }} />自动修复 - 选择要修复的项目</span>}
                          open={autoFixModalVisible}
                          onCancel={() => setAutoFixModalVisible(false)}
                          onOk={async () => {
                            if (selectedFixIndices.length === 0 && selectedWarningIndices.length === 0) {
                              message.warning('请至少选择一个要修复的项目');
                              return;
                            }
                            if (!validateTarget) return;
                            setAutoFixLoading(true);
                            try {
                              const result = await autoFixOntology(validateTarget.id, selectedFixIndices, selectedWarningIndices);
                              if (result.fixed) {
                                message.success(`自动修复完成！成功修复 ${result.fixCount} 项，跳过 ${result.skippedCount} 项`);
                                // 更新校验结果为修复后的结果
                                if (result.afterValidation) {
                                  setValidateResult(result.afterValidation);
                                }
                                if (result.fixDetails && result.fixDetails.length > 0) {
                                  Modal.success({
                                    title: '自动修复结果',
                                    width: 560,
                                    content: (
                                      <div>
                                        <p style={{ marginBottom: 8, color: '#52c41a', fontWeight: 600 }}>
                                          成功修复 {result.fixCount} 项：
                                        </p>
                                        <ul style={{ marginBottom: 12, paddingLeft: 20 }}>
                                          {result.fixDetails.map((d: string, i: number) => (
                                            <li key={i} style={{ fontSize: 13, marginBottom: 4, color: '#389e0d' }}>{d}</li>
                                          ))}
                                        </ul>
                                        {result.skippedCount > 0 && (
                                          <>
                                            {result.skippedErrors && result.skippedErrors.length > 0 && (
                                              <>
                                                <p style={{ marginBottom: 8, color: '#faad14', fontWeight: 600 }}>
                                                  跳过 {result.skippedErrors.length} 个错误（需手动修复）：
                                                </p>
                                                <ul style={{ paddingLeft: 20 }}>
                                                  {result.skippedErrors.map((e: string, i: number) => (
                                                    <li key={i} style={{ fontSize: 13, marginBottom: 4, color: '#cf1322' }}>{e}</li>
                                                  ))}
                                                </ul>
                                              </>
                                            )}
                                            {result.skippedWarnings && result.skippedWarnings.length > 0 && (
                                              <>
                                                <p style={{ marginBottom: 8, color: '#faad14', fontWeight: 600 }}>
                                                  跳过 {result.skippedWarnings.length} 个警告（需手动处理）：
                                                </p>
                                                <ul style={{ paddingLeft: 20 }}>
                                                  {result.skippedWarnings.map((w: string, i: number) => (
                                                    <li key={i} style={{ fontSize: 13, marginBottom: 4, color: '#ad6800' }}>{w}</li>
                                                  ))}
                                                </ul>
                                              </>
                                            )}
                                          </>
                                        )}
                                        {result.afterValidation && result.afterValidation.valid && (
                                          <Alert type="success" showIcon message="修复后重新校验通过，本体结构完整、逻辑一致。" style={{ marginTop: 12 }} />
                                        )}
                                        {result.afterValidation && !result.afterValidation.valid && (
                                          <Alert type="warning" showIcon
                                            message={`修复后仍有 ${result.afterValidation.errors?.length || 0} 个错误，建议再次尝试自动修复或手动处理。`}
                                            style={{ marginTop: 12 }} />
                                        )}
                                      </div>
                                    ),
                                  });
                                }
                                setAutoFixModalVisible(false);
                              } else {
                                message.info(result.message || '没有需要修复的内容');
                              }
                            } catch (e: any) {
                              message.error('自动修复失败: ' + (e.message || '未知错误'));
                            } finally {
                              setAutoFixLoading(false);
                            }
                          }}
                          confirmLoading={autoFixLoading}
                          okText="执行修复"
                          cancelText="取消"
                          width={720}
                        >
                          {/* 错误选择区域 */}
                          {validateResult?.errors && validateResult.errors.length > 0 && (
                            <div style={{ marginBottom: 16 }}>
                              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
                                <span style={{ fontSize: 13, fontWeight: 600, color: '#cf1322' }}>
                                  <CloseCircleOutlined style={{ marginRight: 4 }} />
                                  错误 ({validateResult.errors.length} 项)，已选 <b>{selectedFixIndices.length}</b> 项
                                </span>
                                <Space size={8}>
                                  <Button size="small" onClick={() => setSelectedFixIndices(validateResult?.errors?.map((_: any, i: number) => i) || [])}>全选</Button>
                                  <Button size="small" onClick={() => setSelectedFixIndices([])}>清空</Button>
                                </Space>
                              </div>
                              <div style={{ maxHeight: 200, overflowY: 'auto', border: '1px solid #ffccc7', borderRadius: 6, padding: 8 }}>
                                <Checkbox.Group
                                  value={selectedFixIndices}
                                  onChange={(vals) => setSelectedFixIndices(vals as number[])}
                                  style={{ width: '100%' }}
                                >
                                  {validateResult.errors.map((err: string, idx: number) => {
                                    const parts = err.split('→');
                                    return (
                                      <div key={idx} style={{
                                        padding: '6px 10px',
                                        marginBottom: 4,
                                        border: selectedFixIndices.includes(idx) ? '1px solid #1677ff' : '1px solid #f0f0f0',
                                        borderRadius: 4,
                                        background: selectedFixIndices.includes(idx) ? '#f0f5ff' : '#fff',
                                        transition: 'all 0.2s',
                                      }}>
                                        <Checkbox value={idx} style={{ width: '100%' }}>
                                          <div style={{ display: 'inline-block', verticalAlign: 'top', marginLeft: 8 }}>
                                            <div style={{ color: '#cf1322', fontWeight: 500, fontSize: 12 }}>
                                              <Tag color="error" style={{ marginRight: 4, fontSize: 11 }}>#{idx + 1}</Tag>
                                              {parts[0].trim()}
                                            </div>
                                            {parts.length > 1 && (
                                              <div style={{ fontSize: 11, color: '#389e0d', marginTop: 2 }}>
                                                修复建议: {parts.slice(1).join('→').trim()}
                                              </div>
                                            )}
                                          </div>
                                        </Checkbox>
                                      </div>
                                    );
                                  })}
                                </Checkbox.Group>
                              </div>
                            </div>
                          )}

                          {/* 警告选择区域 */}
                          {validateResult?.warnings && validateResult.warnings.length > 0 && (
                            <div>
                              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
                                <span style={{ fontSize: 13, fontWeight: 600, color: '#ad6800' }}>
                                  <WarningOutlined style={{ marginRight: 4 }} />
                                  警告 ({validateResult.warnings.length} 项)，已选 <b>{selectedWarningIndices.length}</b> 项
                                </span>
                                <Space size={8}>
                                  <Button size="small" onClick={() => setSelectedWarningIndices(validateResult?.warnings?.map((_: any, i: number) => i) || [])}>全选</Button>
                                  <Button size="small" onClick={() => setSelectedWarningIndices([])}>清空</Button>
                                </Space>
                              </div>
                              <div style={{ maxHeight: 200, overflowY: 'auto', border: '1px solid #ffe58f', borderRadius: 6, padding: 8 }}>
                                <Checkbox.Group
                                  value={selectedWarningIndices}
                                  onChange={(vals) => setSelectedWarningIndices(vals as number[])}
                                  style={{ width: '100%' }}
                                >
                                  {validateResult.warnings.map((warn: string, idx: number) => {
                                    const parts = warn.split('→');
                                    return (
                                      <div key={idx} style={{
                                        padding: '6px 10px',
                                        marginBottom: 4,
                                        border: selectedWarningIndices.includes(idx) ? '1px solid #faad14' : '1px solid #f0f0f0',
                                        borderRadius: 4,
                                        background: selectedWarningIndices.includes(idx) ? '#fffbe6' : '#fff',
                                        transition: 'all 0.2s',
                                      }}>
                                        <Checkbox value={idx} style={{ width: '100%' }}>
                                          <div style={{ display: 'inline-block', verticalAlign: 'top', marginLeft: 8 }}>
                                            <div style={{ color: '#ad6800', fontWeight: 500, fontSize: 12 }}>
                                              <Tag color="warning" style={{ marginRight: 4, fontSize: 11 }}>#{idx + 1}</Tag>
                                              {parts[0].trim()}
                                            </div>
                                            {parts.length > 1 && (
                                              <div style={{ fontSize: 11, color: '#d48806', marginTop: 2 }}>
                                                修复建议: {parts.slice(1).join('→').trim()}
                                              </div>
                                            )}
                                          </div>
                                        </Checkbox>
                                      </div>
                                    );
                                  })}
                                </Checkbox.Group>
                              </div>
                            </div>
                          )}
                        </Modal>
                      </div>
                    )}
                  </div>
                ),
              },
              {
                key: 'hermit',
                label: (
                  <span>
                    <NodeIndexOutlined />
                    HermiT 推理验证
                  </span>
                ),
                children: (
                  <div>
                    <Alert
                      type="info"
                      showIcon
                      message="使用 HermiT 推理器执行 OWL 2 DL 完整语义推理：一致性检查、分类推断、发现隐含关系"
                      style={{ marginBottom: 12 }}
                    />
                    <Space style={{ marginBottom: 16 }}>
                      <Button
                        type="primary"
                        icon={<NodeIndexOutlined />}
                        loading={hermitLoading}
                        onClick={handleHermitReason}
                      >
                        执行 HermiT 推理
                      </Button>
                    </Space>

                    {hermitLoading && (
                      <div style={{ textAlign: 'center', padding: 20 }}><Spin tip="HermiT 推理中，可能需要数秒..."><div style={{ padding: 20 }}>HermiT 推理中，可能需要数秒...</div></Spin></div>
                    )}

                    {hermitResult && !hermitLoading && (
                      <div>
                        {hermitResult.error ? (
                          <Alert type="error" showIcon message="推理失败" description={hermitResult.message} />
                        ) : (
                          <>
                            {/* 推理概览 */}
                            <Descriptions size="small" bordered column={4} style={{ marginBottom: 16 }}>
                              <Descriptions.Item label="一致性">{hermitResult.consistent ? <Tag color="success">一致</Tag> : <Tag color="error">不一致</Tag>}</Descriptions.Item>
                              <Descriptions.Item label="推理器">{String(hermitResult.reasonerName ?? '-')} {String(hermitResult.reasonerVersion ?? '-')}</Descriptions.Item>
                              <Descriptions.Item label="推理耗时">{String(hermitResult.preparationTimeMs ?? '-')}ms</Descriptions.Item>
                              <Descriptions.Item label="公理总数">{String(hermitResult.totalAxioms ?? '-')}</Descriptions.Item>
                              <Descriptions.Item label="类总数">{String(hermitResult.totalClasses ?? '-')}</Descriptions.Item>
                              <Descriptions.Item label="对象属性">{String(hermitResult.totalObjectProperties ?? '-')}</Descriptions.Item>
                              <Descriptions.Item label="数据属性">{String(hermitResult.totalDatatypeProperties ?? '-')}</Descriptions.Item>
                              <Descriptions.Item label="个体总数">{String(hermitResult.totalIndividuals ?? 0)}</Descriptions.Item>
                            </Descriptions>

                            {/* ========== 能力1: 本体一致性检测 ========== */}
                            <Card size="small" title={<Space><SafetyCertificateOutlined style={{ color: '#f5222d' }} /><span>能力1：本体一致性检测</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>检测本体中是否存在逻辑矛盾，如不可满足类、互斥冲突等</div>
                              {Array.isArray(hermitResult.inconsistencies) && hermitResult.inconsistencies.length > 0 ? (
                                hermitResult.inconsistencies.map((item: any, idx: number) => (
                                  <Alert key={idx} type="error" showIcon message={String(item)} style={{ marginBottom: 4 }} />
                                ))
                              ) : (
                                <Alert type="success" showIcon message="本体一致，未检测到逻辑矛盾" />
                              )}
                              {Array.isArray(hermitResult.unsatisfiableClasses) && hermitResult.unsatisfiableClasses.length > 0 && (
                                <div style={{ marginTop: 8 }}>
                                  <Text type="danger" strong>不可满足类（等同于 owl:Nothing）：</Text>
                                  <ul style={{ margin: '4px 0 0', paddingLeft: 20 }}>
                                    {hermitResult.unsatisfiableClasses.map((cls: any, idx: number) => (
                                      <li key={idx}><Text code>{String(cls)}</Text></li>
                                    ))}
                                  </ul>
                                </div>
                              )}
                              {/* 等价类 */}
                              {hermitResult.equivalentClasses && typeof hermitResult.equivalentClasses === 'object' && Object.keys(hermitResult.equivalentClasses).length > 0 && (
                                <div style={{ marginTop: 8 }}>
                                  <Text strong>推断等价类：</Text>
                                  {Object.entries(hermitResult.equivalentClasses).map(([cls, equivs]: [string, any], idx: number) => (
                                    <div key={idx} style={{ padding: '2px 8px', fontSize: 12, color: '#1890ff' }}>
                                      <Tag>{cls}</Tag> 等价于 <Tag color="blue">{Array.isArray(equivs) ? equivs.join('、') : String(equivs)}</Tag>
                                    </div>
                                  ))}
                                </div>
                              )}
                              {/* 互斥类 */}
                              {hermitResult.disjointClasses && typeof hermitResult.disjointClasses === 'object' && Object.keys(hermitResult.disjointClasses).length > 0 && (
                                <div style={{ marginTop: 8 }}>
                                  <Text strong style={{ color: '#fa8c16' }}>互斥类关系：</Text>
                                  {Object.entries(hermitResult.disjointClasses).map(([cls, disjoints]: [string, any], idx: number) => (
                                    <div key={idx} style={{ padding: '2px 8px', fontSize: 12, color: '#fa8c16' }}>
                                      <Tag>{cls}</Tag> 互斥于 <Tag color="orange">{Array.isArray(disjoints) ? disjoints.join('、') : String(disjoints)}</Tag>
                                    </div>
                                  ))}
                                </div>
                              )}
                            </Card>

                            {/* ========== 能力2: 类层级关系推理 ========== */}
                            <Card size="small" title={<Space><ApartmentOutlined style={{ color: '#722ed1' }} /><span>能力2：类层级关系推理</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>自动推断并完善概念之间的继承关系，发现隐含的父类和子类</div>
                              {/* 推断子类（已有） */}
                              {hermitResult.inferredHierarchy && typeof hermitResult.inferredHierarchy === 'object' && Object.keys(hermitResult.inferredHierarchy).length > 0 ? (
                                <div style={{ marginBottom: 8 }}>
                                  <Text strong>推断子类层次：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    dataSource={Object.entries(hermitResult.inferredHierarchy).map(([parent, children]: [string, any], idx: number) => ({
                                      key: idx, parent, inferredChildren: Array.isArray(children) ? children.join('、') : String(children ?? ''),
                                    }))}
                                    columns={[
                                      { title: '父类', dataIndex: 'parent', key: 'parent', width: 200 },
                                      { title: '推断子类', dataIndex: 'inferredChildren', key: 'inferredChildren' },
                                    ]}
                                  />
                                </div>
                              ) : (
                                <div style={{ marginBottom: 8 }}><Empty description="无推断的子类层次" image={Empty.PRESENTED_IMAGE_SIMPLE} /></div>
                              )}
                              {/* 推断超类（新增） */}
                              {hermitResult.inferredSuperClasses && typeof hermitResult.inferredSuperClasses === 'object' && Object.keys(hermitResult.inferredSuperClasses).length > 0 ? (
                                <div>
                                  <Text strong>推断超类层次（隐含父类）：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    dataSource={Object.entries(hermitResult.inferredSuperClasses).map(([cls, supers]: [string, any], idx: number) => ({
                                      key: idx, className: cls, superClassNames: Array.isArray(supers) ? supers.join('、') : String(supers ?? ''),
                                    }))}
                                    columns={[
                                      { title: '类', dataIndex: 'className', key: 'className', width: 200 },
                                      { title: '推断超类', dataIndex: 'superClassNames', key: 'superClassNames' },
                                    ]}
                                  />
                                </div>
                              ) : null}
                            </Card>

                            {/* ========== 能力3: 实例归属判断 ========== */}
                            <Card size="small" title={<Space><NodeIndexOutlined style={{ color: '#13c2c2' }} /><span>能力3：实例归属判断</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>判断个体是否属于特定概念，自动补全隐含的类型归属</div>
                              {(hermitResult.totalIndividuals ?? 0) === 0 ? (
                                <Empty description="当前本体未定义任何个体（Named Individual），如需实例推理请在 TTL 中声明个体" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                              ) : (
                                <>
                                  {hermitResult.inferredIndividualTypes && typeof hermitResult.inferredIndividualTypes === 'object' && Object.keys(hermitResult.inferredIndividualTypes).length > 0 ? (
                                    <div style={{ marginBottom: 8 }}>
                                      <Text strong>个体类型归属推断：</Text>
                                      <Table
                                        size="small" bordered pagination={{ pageSize: 5 }}
                                        dataSource={Object.entries(hermitResult.inferredIndividualTypes).map(([individual, types]: [string, any], idx: number) => ({
                                          key: idx, individual, typeNames: Array.isArray(types) ? types.join('、') : String(types ?? ''),
                                        }))}
                                        columns={[
                                          { title: '个体', dataIndex: 'individual', key: 'individual', width: 200 },
                                          { title: '推断归属类型', dataIndex: 'typeNames', key: 'typeNames' },
                                        ]}
                                      />
                                    </div>
                                  ) : null}
                                  {hermitResult.classInstances && typeof hermitResult.classInstances === 'object' && Object.keys(hermitResult.classInstances).length > 0 ? (
                                    <div>
                                      <Text strong>各类实例分布：</Text>
                                      <Table
                                        size="small" bordered pagination={{ pageSize: 5 }}
                                        dataSource={Object.entries(hermitResult.classInstances).map(([cls, instances]: [string, any], idx: number) => ({
                                          key: idx, className: cls, instanceNames: Array.isArray(instances) ? instances.join('、') : String(instances ?? ''),
                                        }))}
                                        columns={[
                                          { title: '类', dataIndex: 'className', key: 'className', width: 200 },
                                          { title: '包含实例', dataIndex: 'instanceNames', key: 'instanceNames' },
                                        ]}
                                      />
                                    </div>
                                  ) : null}
                                </>
                              )}
                            </Card>

                            {/* ========== 能力4: 属性与关系推导 ========== */}
                            <Card size="small" title={<Space><LinkOutlined style={{ color: '#eb2f96' }} /><span>能力4：属性与关系推导</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>推导属性特征（传递性、对称性等）、逆属性关系、等价属性</div>
                              {/* 属性特征 */}
                              {hermitResult.propertyCharacteristics && typeof hermitResult.propertyCharacteristics === 'object' && Object.keys(hermitResult.propertyCharacteristics).length > 0 ? (
                                <div style={{ marginBottom: 8 }}>
                                  <Text strong>属性特征推导：</Text>
                                  {Object.entries(hermitResult.propertyCharacteristics).map(([prop, chars]: [string, any], idx: number) => (
                                    <div key={idx} style={{ padding: '2px 8px', fontSize: 12 }}>
                                      <Tag color="magenta">{prop}</Tag>
                                      {Array.isArray(chars) ? chars.map((c: string, ci: number) => (
                                        <Tag key={ci} style={{ fontSize: 11 }}>{c}</Tag>
                                      )) : <Tag style={{ fontSize: 11 }}>{String(chars)}</Tag>}
                                    </div>
                                  ))}
                                </div>
                              ) : (
                                <div style={{ marginBottom: 8 }}><Text type="secondary" style={{ fontSize: 12 }}>未推断出额外的属性特征</Text></div>
                              )}
                              {/* 逆属性 */}
                              {hermitResult.inverseProperties && typeof hermitResult.inverseProperties === 'object' && Object.keys(hermitResult.inverseProperties).length > 0 ? (
                                <div style={{ marginBottom: 8 }}>
                                  <Text strong>逆属性关系：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    dataSource={Object.entries(hermitResult.inverseProperties).map(([prop, inverse]: [string, any], idx: number) => ({
                                      key: idx, property: prop, inverseProperty: String(inverse ?? ''),
                                    }))}
                                    columns={[
                                      { title: '属性', dataIndex: 'property', key: 'property', width: 200 },
                                      { title: '逆属性', dataIndex: 'inverseProperty', key: 'inverseProperty' },
                                    ]}
                                  />
                                </div>
                              ) : null}
                              {/* 等价属性 */}
                              {hermitResult.equivalentProperties && typeof hermitResult.equivalentProperties === 'object' && Object.keys(hermitResult.equivalentProperties).length > 0 ? (
                                <div style={{ marginBottom: 8 }}>
                                  <Text strong>等价属性：</Text>
                                  {Object.entries(hermitResult.equivalentProperties).map(([prop, equivs]: [string, any], idx: number) => (
                                    <div key={idx} style={{ padding: '2px 8px', fontSize: 12 }}>
                                      <Tag color="magenta">{prop}</Tag> 等价于 <Tag color="volcano">{Array.isArray(equivs) ? equivs.join('、') : String(equivs)}</Tag>
                                    </div>
                                  ))}
                                </div>
                              ) : null}
                              {/* 隐含属性层次 */}
                              {hermitResult.inferredPropertyHierarchy && typeof hermitResult.inferredPropertyHierarchy === 'object' && Object.keys(hermitResult.inferredPropertyHierarchy).length > 0 ? (
                                <div>
                                  <Text strong>隐含属性层次：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    scroll={{ y: 300 }}
                                    dataSource={Object.entries(hermitResult.inferredPropertyHierarchy).map(([parent, children]: [string, any], idx: number) => ({
                                      key: idx, parent, inferredChildren: Array.isArray(children) ? children.join('、') : String(children ?? ''),
                                    }))}
                                    columns={[
                                      { title: '父属性', dataIndex: 'parent', key: 'parent', width: 200 },
                                      { title: '推断子属性', dataIndex: 'inferredChildren', key: 'inferredChildren' },
                                    ]}
                                  />
                                </div>
                              ) : (
                                <div><Empty description="无推断的属性层次关系" image={Empty.PRESENTED_IMAGE_SIMPLE} /></div>
                              )}
                            </Card>

                            {/* ========== 能力5: 数据属性推导 ========== */}
                            <Card size="small" title={<Space><DatabaseOutlined style={{ color: '#52c41a' }} /><span>能力5：数据属性推导</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>推导数据属性层次关系和数据属性所属类</div>
                              {hermitResult.inferredDataPropertyHierarchy && typeof hermitResult.inferredDataPropertyHierarchy === 'object' && Object.keys(hermitResult.inferredDataPropertyHierarchy).length > 0 ? (
                                <div style={{ marginBottom: 8 }}>
                                  <Text strong>数据属性层次：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    dataSource={Object.entries(hermitResult.inferredDataPropertyHierarchy).map(([parent, children]: [string, any], idx: number) => ({
                                      key: idx, parent, inferredChildren: Array.isArray(children) ? children.join('、') : String(children ?? ''),
                                    }))}
                                    columns={[
                                      { title: '父数据属性', dataIndex: 'parent', key: 'parent', width: 200 },
                                      { title: '推断子数据属性', dataIndex: 'inferredChildren', key: 'inferredChildren' },
                                    ]}
                                  />
                                </div>
                              ) : (
                                <div style={{ marginBottom: 8 }}><Text type="secondary" style={{ fontSize: 12 }}>未推断出数据属性层次关系</Text></div>
                              )}
                              {hermitResult.dataPropertyDomains && typeof hermitResult.dataPropertyDomains === 'object' && Object.keys(hermitResult.dataPropertyDomains).length > 0 ? (
                                <div>
                                  <Text strong>数据属性定义域：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    dataSource={Object.entries(hermitResult.dataPropertyDomains).map(([dp, domains]: [string, any], idx: number) => ({
                                      key: idx, dataProperty: dp, domainClasses: Array.isArray(domains) ? domains.join('、') : String(domains ?? ''),
                                    }))}
                                    columns={[
                                      { title: '数据属性', dataIndex: 'dataProperty', key: 'dataProperty', width: 200 },
                                      { title: '定义域类', dataIndex: 'domainClasses', key: 'domainClasses' },
                                    ]}
                                  />
                                </div>
                              ) : null}
                            </Card>

                            {/* ========== 能力6: SWRL 规则推导 ========== */}
                            <Card size="small" title={<Space><ThunderboltOutlined style={{ color: '#722ed1' }} /><span>能力6：SWRL 规则推导</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>检查本体中的 SWRL 规则定义和推导结果</div>
                              {hermitResult.swrlRuleResults && Array.isArray(hermitResult.swrlRuleResults) && hermitResult.swrlRuleResults.length > 0 ? (
                                hermitResult.swrlRuleResults.map((item: any, idx: number) => (
                                  <Alert key={idx} type={String(item).includes('未定义') ? 'warning' : 'info'} showIcon message={String(item)} style={{ marginBottom: 4 }} />
                                ))
                              ) : (
                                <Alert type="warning" showIcon message="当前本体未定义 SWRL 规则，如需规则推理请在 TTL 中声明 SWRL 规则" />
                              )}
                            </Card>
                          </>
                        )}
                      </div>
                    )}
                  </div>
                ),
              },
              {
                key: 'pellet',
                label: (
                  <span>
                    <ExperimentOutlined />
                    Pellet 推理验证
                  </span>
                ),
                children: (
                  <div>
                    <Alert
                      type="info"
                      showIcon
                      message="使用 Pellet OWL 2 DL 推理器进行完整语义推理：一致性检查、分类、发现隐含关系"
                      style={{ marginBottom: 12 }}
                    />

                    <Space style={{ marginBottom: 16 }}>
                      <Button
                        type="primary"
                        icon={<ExperimentOutlined />}
                        loading={pelletLoading}
                        onClick={handlePelletReason}
                      >
                        执行 Pellet 推理
                      </Button>
                    </Space>

                    {pelletLoading && (
                      <div style={{ textAlign: 'center', padding: 20 }}><Spin tip="Pellet 推理中，可能需要数秒..."><div style={{ padding: 20 }}>Pellet 推理中，可能需要数秒...</div></Spin></div>
                    )}

                    {pelletResult && !pelletLoading && (
                      <div>
                        {pelletResult.error ? (
                          <Alert type="error" showIcon message="推理失败" description={pelletResult.message} />
                        ) : (
                          <>
                            <Descriptions size="small" bordered column={4} style={{ marginBottom: 16 }}>
                              <Descriptions.Item label="一致性">{pelletResult.consistent ? <Tag color="success">一致</Tag> : <Tag color="error">不一致</Tag>}</Descriptions.Item>
                              <Descriptions.Item label="推理器">{String(pelletResult.reasonerName ?? '-')} {String(pelletResult.reasonerVersion ?? '-')}</Descriptions.Item>
                              <Descriptions.Item label="推理耗时">{String(pelletResult.preparationTimeMs ?? '-')}ms</Descriptions.Item>
                              <Descriptions.Item label="公理总数">{String(pelletResult.totalAxioms ?? '-')}</Descriptions.Item>
                              <Descriptions.Item label="类总数">{String(pelletResult.totalClasses ?? '-')}</Descriptions.Item>
                              <Descriptions.Item label="对象属性">{String(pelletResult.totalObjectProperties ?? '-')}</Descriptions.Item>
                              <Descriptions.Item label="数据属性">{String(pelletResult.totalDatatypeProperties ?? '-')}</Descriptions.Item>
                              <Descriptions.Item label="个体总数">{String(pelletResult.totalIndividuals ?? 0)}</Descriptions.Item>
                            </Descriptions>

                            <Card size="small" title={<Space><SafetyCertificateOutlined style={{ color: '#f5222d' }} /><span>能力1：本体一致性检测</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>检测本体中是否存在逻辑矛盾，如不可满足类、互斥冲突等</div>
                              {Array.isArray(pelletResult.inconsistencies) && pelletResult.inconsistencies.length > 0 ? (
                                pelletResult.inconsistencies.map((item: any, idx: number) => (
                                  <Alert key={idx} type="error" showIcon message={String(item)} style={{ marginBottom: 4 }} />
                                ))
                              ) : (
                                <Alert type="success" showIcon message="本体一致，未检测到逻辑矛盾" />
                              )}
                              {Array.isArray(pelletResult.unsatisfiableClasses) && pelletResult.unsatisfiableClasses.length > 0 && (
                                <div style={{ marginTop: 8 }}>
                                  <Text type="danger" strong>不可满足类（等同于 owl:Nothing）：</Text>
                                  <ul style={{ margin: '4px 0 0', paddingLeft: 20 }}>
                                    {pelletResult.unsatisfiableClasses.map((cls: any, idx: number) => (
                                      <li key={idx}><Text code>{String(cls)}</Text></li>
                                    ))}
                                  </ul>
                                </div>
                              )}
                              {pelletResult.equivalentClasses && typeof pelletResult.equivalentClasses === 'object' && Object.keys(pelletResult.equivalentClasses).length > 0 && (
                                <div style={{ marginTop: 8 }}>
                                  <Text strong>推断等价类：</Text>
                                  {Object.entries(pelletResult.equivalentClasses).map(([cls, equivs]: [string, any], idx: number) => (
                                    <div key={idx} style={{ padding: '2px 8px', fontSize: 12, color: '#1890ff' }}>
                                      <Tag>{cls}</Tag> 等价于 <Tag color="blue">{Array.isArray(equivs) ? equivs.join('、') : String(equivs)}</Tag>
                                    </div>
                                  ))}
                                </div>
                              )}
                              {pelletResult.disjointClasses && typeof pelletResult.disjointClasses === 'object' && Object.keys(pelletResult.disjointClasses).length > 0 && (
                                <div style={{ marginTop: 8 }}>
                                  <Text strong style={{ color: '#fa8c16' }}>互斥类关系：</Text>
                                  {Object.entries(pelletResult.disjointClasses).map(([cls, disjoints]: [string, any], idx: number) => (
                                    <div key={idx} style={{ padding: '2px 8px', fontSize: 12, color: '#fa8c16' }}>
                                      <Tag>{cls}</Tag> 互斥于 <Tag color="orange">{Array.isArray(disjoints) ? disjoints.join('、') : String(disjoints)}</Tag>
                                    </div>
                                  ))}
                                </div>
                              )}
                            </Card>

                            <Card size="small" title={<Space><ApartmentOutlined style={{ color: '#722ed1' }} /><span>能力2：类层级关系推理</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>自动推断并完善概念之间的继承关系，发现隐含的父类和子类</div>
                              {pelletResult.inferredHierarchy && typeof pelletResult.inferredHierarchy === 'object' && Object.keys(pelletResult.inferredHierarchy).length > 0 ? (
                                <div style={{ marginBottom: 8 }}>
                                  <Text strong>推断子类层次：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    dataSource={Object.entries(pelletResult.inferredHierarchy).map(([parent, children]: [string, any], idx: number) => ({
                                      key: idx, parent, inferredChildren: Array.isArray(children) ? children.join('、') : String(children ?? ''),
                                    }))}
                                    columns={[
                                      { title: '父类', dataIndex: 'parent', key: 'parent', width: 200 },
                                      { title: '推断子类', dataIndex: 'inferredChildren', key: 'inferredChildren' },
                                    ]}
                                  />
                                </div>
                              ) : (
                                <div style={{ marginBottom: 8 }}><Empty description="无推断的子类层次" image={Empty.PRESENTED_IMAGE_SIMPLE} /></div>
                              )}
                              {pelletResult.inferredSuperClasses && typeof pelletResult.inferredSuperClasses === 'object' && Object.keys(pelletResult.inferredSuperClasses).length > 0 ? (
                                <div>
                                  <Text strong>推断超类层次（隐含父类）：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    dataSource={Object.entries(pelletResult.inferredSuperClasses).map(([cls, supers]: [string, any], idx: number) => ({
                                      key: idx, className: cls, superClassNames: Array.isArray(supers) ? supers.join('、') : String(supers ?? ''),
                                    }))}
                                    columns={[
                                      { title: '类', dataIndex: 'className', key: 'className', width: 200 },
                                      { title: '推断超类', dataIndex: 'superClassNames', key: 'superClassNames' },
                                    ]}
                                  />
                                </div>
                              ) : null}
                            </Card>

                            <Card size="small" title={<Space><NodeIndexOutlined style={{ color: '#13c2c2' }} /><span>能力3：实例归属判断</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>判断个体是否属于特定概念，自动补全隐含的类型归属</div>
                              {(pelletResult.totalIndividuals ?? 0) === 0 ? (
                                <Empty description="当前本体未定义任何个体（Named Individual），如需实例推理请在 TTL 中声明个体" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                              ) : (
                                <>
                                  {pelletResult.inferredIndividualTypes && typeof pelletResult.inferredIndividualTypes === 'object' && Object.keys(pelletResult.inferredIndividualTypes).length > 0 ? (
                                    <div style={{ marginBottom: 8 }}>
                                      <Text strong>个体类型归属推断：</Text>
                                      <Table
                                        size="small" bordered pagination={{ pageSize: 5 }}
                                        dataSource={Object.entries(pelletResult.inferredIndividualTypes).map(([individual, types]: [string, any], idx: number) => ({
                                          key: idx, individual, typeNames: Array.isArray(types) ? types.join('、') : String(types ?? ''),
                                        }))}
                                        columns={[
                                          { title: '个体', dataIndex: 'individual', key: 'individual', width: 200 },
                                          { title: '推断归属类型', dataIndex: 'typeNames', key: 'typeNames' },
                                        ]}
                                      />
                                    </div>
                                  ) : null}
                                  {pelletResult.classInstances && typeof pelletResult.classInstances === 'object' && Object.keys(pelletResult.classInstances).length > 0 ? (
                                    <div>
                                      <Text strong>各类实例分布：</Text>
                                      <Table
                                        size="small" bordered pagination={{ pageSize: 5 }}
                                        dataSource={Object.entries(pelletResult.classInstances).map(([cls, instances]: [string, any], idx: number) => ({
                                          key: idx, className: cls, instanceNames: Array.isArray(instances) ? instances.join('、') : String(instances ?? ''),
                                        }))}
                                        columns={[
                                          { title: '类', dataIndex: 'className', key: 'className', width: 200 },
                                          { title: '包含实例', dataIndex: 'instanceNames', key: 'instanceNames' },
                                        ]}
                                      />
                                    </div>
                                  ) : null}
                                </>
                              )}
                            </Card>

                            <Card size="small" title={<Space><LinkOutlined style={{ color: '#eb2f96' }} /><span>能力4：属性与关系推导</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>推导属性特征（传递性、对称性等）、逆属性关系、等价属性</div>
                              {pelletResult.propertyCharacteristics && typeof pelletResult.propertyCharacteristics === 'object' && Object.keys(pelletResult.propertyCharacteristics).length > 0 ? (
                                <div style={{ marginBottom: 8 }}>
                                  <Text strong>属性特征推导：</Text>
                                  {Object.entries(pelletResult.propertyCharacteristics).map(([prop, chars]: [string, any], idx: number) => (
                                    <div key={idx} style={{ padding: '2px 8px', fontSize: 12 }}>
                                      <Tag color="magenta">{prop}</Tag>
                                      {Array.isArray(chars) ? chars.map((c: string, ci: number) => (
                                        <Tag key={ci} style={{ fontSize: 11 }}>{c}</Tag>
                                      )) : <Tag style={{ fontSize: 11 }}>{String(chars)}</Tag>}
                                    </div>
                                  ))}
                                </div>
                              ) : (
                                <div style={{ marginBottom: 8 }}><Text type="secondary" style={{ fontSize: 12 }}>未推断出额外的属性特征</Text></div>
                              )}
                              {pelletResult.inverseProperties && typeof pelletResult.inverseProperties === 'object' && Object.keys(pelletResult.inverseProperties).length > 0 ? (
                                <div style={{ marginBottom: 8 }}>
                                  <Text strong>逆属性关系：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    dataSource={Object.entries(pelletResult.inverseProperties).map(([prop, inverse]: [string, any], idx: number) => ({
                                      key: idx, property: prop, inverseProperty: String(inverse ?? ''),
                                    }))}
                                    columns={[
                                      { title: '属性', dataIndex: 'property', key: 'property', width: 200 },
                                      { title: '逆属性', dataIndex: 'inverseProperty', key: 'inverseProperty' },
                                    ]}
                                  />
                                </div>
                              ) : null}
                              {pelletResult.equivalentProperties && typeof pelletResult.equivalentProperties === 'object' && Object.keys(pelletResult.equivalentProperties).length > 0 ? (
                                <div style={{ marginBottom: 8 }}>
                                  <Text strong>等价属性：</Text>
                                  {Object.entries(pelletResult.equivalentProperties).map(([prop, equivs]: [string, any], idx: number) => (
                                    <div key={idx} style={{ padding: '2px 8px', fontSize: 12 }}>
                                      <Tag color="magenta">{prop}</Tag> 等价于 <Tag color="volcano">{Array.isArray(equivs) ? equivs.join('、') : String(equivs)}</Tag>
                                    </div>
                                  ))}
                                </div>
                              ) : null}
                              {pelletResult.inferredPropertyHierarchy && typeof pelletResult.inferredPropertyHierarchy === 'object' && Object.keys(pelletResult.inferredPropertyHierarchy).length > 0 ? (
                                <div>
                                  <Text strong>隐含属性层次：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    scroll={{ y: 300 }}
                                    dataSource={Object.entries(pelletResult.inferredPropertyHierarchy).map(([parent, children]: [string, any], idx: number) => ({
                                      key: idx, parent, inferredChildren: Array.isArray(children) ? children.join('、') : String(children ?? ''),
                                    }))}
                                    columns={[
                                      { title: '父属性', dataIndex: 'parent', key: 'parent', width: 200 },
                                      { title: '推断子属性', dataIndex: 'inferredChildren', key: 'inferredChildren' },
                                    ]}
                                  />
                                </div>
                              ) : (
                                <div><Empty description="无推断的属性层次关系" image={Empty.PRESENTED_IMAGE_SIMPLE} /></div>
                              )}
                            </Card>

                            {/* ========== 能力5: 数据属性推导 ========== */}
                            <Card size="small" title={<Space><DatabaseOutlined style={{ color: '#52c41a' }} /><span>能力5：数据属性推导</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>推导数据属性层次关系和数据属性所属类</div>
                              {pelletResult.inferredDataPropertyHierarchy && typeof pelletResult.inferredDataPropertyHierarchy === 'object' && Object.keys(pelletResult.inferredDataPropertyHierarchy).length > 0 ? (
                                <div style={{ marginBottom: 8 }}>
                                  <Text strong>数据属性层次：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    dataSource={Object.entries(pelletResult.inferredDataPropertyHierarchy).map(([parent, children]: [string, any], idx: number) => ({
                                      key: idx, parent, inferredChildren: Array.isArray(children) ? children.join('、') : String(children ?? ''),
                                    }))}
                                    columns={[
                                      { title: '父数据属性', dataIndex: 'parent', key: 'parent', width: 200 },
                                      { title: '推断子数据属性', dataIndex: 'inferredChildren', key: 'inferredChildren' },
                                    ]}
                                  />
                                </div>
                              ) : (
                                <div style={{ marginBottom: 8 }}><Text type="secondary" style={{ fontSize: 12 }}>未推断出数据属性层次关系</Text></div>
                              )}
                              {pelletResult.dataPropertyDomains && typeof pelletResult.dataPropertyDomains === 'object' && Object.keys(pelletResult.dataPropertyDomains).length > 0 ? (
                                <div>
                                  <Text strong>数据属性定义域：</Text>
                                  <Table
                                    size="small" bordered pagination={{ pageSize: 5 }}
                                    dataSource={Object.entries(pelletResult.dataPropertyDomains).map(([dp, domains]: [string, any], idx: number) => ({
                                      key: idx, dataProperty: dp, domainClasses: Array.isArray(domains) ? domains.join('、') : String(domains ?? ''),
                                    }))}
                                    columns={[
                                      { title: '数据属性', dataIndex: 'dataProperty', key: 'dataProperty', width: 200 },
                                      { title: '定义域类', dataIndex: 'domainClasses', key: 'domainClasses' },
                                    ]}
                                  />
                                </div>
                              ) : null}
                            </Card>

                            {/* ========== 能力6: SWRL 规则推导 ========== */}
                            <Card size="small" title={<Space><ThunderboltOutlined style={{ color: '#722ed1' }} /><span>能力6：SWRL 规则推导</span></Space>} style={{ marginBottom: 12 }}>
                              <div style={{ color: '#666', marginBottom: 8, fontSize: 12 }}>检查本体中的 SWRL 规则定义和推导结果</div>
                              {pelletResult.swrlRuleResults && Array.isArray(pelletResult.swrlRuleResults) && pelletResult.swrlRuleResults.length > 0 ? (
                                pelletResult.swrlRuleResults.map((item: any, idx: number) => (
                                  <Alert key={idx} type={String(item).includes('未定义') ? 'warning' : 'info'} showIcon message={String(item)} style={{ marginBottom: 4 }} />
                                ))
                              ) : (
                                <Alert type="warning" showIcon message="当前本体未定义 SWRL 规则，如需规则推理请在 TTL 中声明 SWRL 规则" />
                              )}
                            </Card>
                          </>
                        )}
                      </div>
                    )}
                  </div>
                ),
              },
              {
                key: 'protege',
                label: (
                  <span>
                    <NodeIndexOutlined />
                    Protégé 精修
                  </span>
                ),
                children: (
                  <div>
                    <Alert
                      type="info"
                      showIcon
                      message="Protégé 风格本体精修 — 通过类层次、对象属性、业务规则和可视化图形管理本体模型"
                      style={{ marginBottom: 12 }}
                    />
                    <Space style={{ marginBottom: 12 }}>
                      <Button icon={<RedoOutlined />} onClick={loadProtegeData}>刷新数据</Button>
                      <Button type="primary" icon={<SaveOutlined />} loading={protegeSaving} onClick={handleSaveTtl}>保存 TTL</Button>
                      <Button icon={<DownloadOutlined />} onClick={handleExportForProtege}>导出 TTL</Button>
                    </Space>

                    <Tabs
                      activeKey={protegeActiveTab}
                      onChange={(key) => {
                        setProtegeActiveTab(key);
                        if (key === 'graph') {
                          // 切换到可视化时，延迟渲染确保 DOM 已挂载
                          setTimeout(() => renderProtegeGraph(), 100);
                        }
                      }}
                      type="card"
                      size="small"
                      items={[
                        {
                          key: 'classes',
                          label: <span><ApartmentOutlined /> 类层次（对象类型）</span>,
                          children: (
                            <div>
                              <div style={{ marginBottom: 12, display: 'flex', justifyContent: 'space-between' }}>
                                <Text type="secondary">管理本体的 OWL 类层次结构，支持添加、编辑、删除类及其继承关系</Text>
                                <Button size="small" type="primary" icon={<PlusOutlined />} onClick={handleAddClass}>添加类（对象）</Button>
                              </div>
                              {(() => {
                                const { columns, dataSource } = buildClassColumns(protegeClasses);
                                return (
                                  <>
                                    <div style={{ marginBottom: 8 }}>
                                      <Text type="secondary" style={{ fontSize: 12 }}>共 <Text strong>{protegeClasses.length}</Text> 个类</Text>
                                    </div>
                                    <Table
                                      size="small"
                                      bordered
                                      dataSource={dataSource}
                                      rowKey="id"
                                      pagination={{ size: 'small', showSizeChanger: false, pageSize: 20, showTotal: (total) => `共 ${total} 条` }}
                                      scroll={{ y: 420 }}
                                      columns={columns}
                                    />
                                  </>
                                );
                              })()}
                            </div>
                          ),
                        },
                        {
                          key: 'properties',
                          label: <span><LinkOutlined /> 对象属性关系（Link）</span>,
                          children: (
                            <div>
                              <div style={{ marginBottom: 12, display: 'flex', justifyContent: 'space-between' }}>
                                <Text type="secondary">管理本体的 OWL 对象属性，定义类与类之间的关系</Text>
                                <Button size="small" type="primary" icon={<PlusOutlined />} onClick={handleAddLink}>添加对象属性关系</Button>
                              </div>

                              {/* 关系统计概览 */}
                              {protegeProperties.length > 0 && (
                                <Card size="small" style={{ marginBottom: 12 }} title={<Text strong style={{ fontSize: 13 }}>关系连接概览</Text>}>
                                  <Row gutter={16}>
                                    <Col span={6}>
                                      <Statistic title="关系总数" value={protegeProperties.length} valueStyle={{ fontSize: 20, color: '#1677ff' }} />
                                    </Col>
                                    <Col span={6}>
                                      <Statistic
                                        title="起始类数"
                                        value={new Set(protegeProperties.map((p: any) => p.sourceType).filter(Boolean)).size}
                                        valueStyle={{ fontSize: 20, color: '#52c41a' }}
                                      />
                                    </Col>
                                    <Col span={6}>
                                      <Statistic
                                        title="目标类数"
                                        value={new Set(protegeProperties.map((p: any) => p.targetType).filter(Boolean)).size}
                                        valueStyle={{ fontSize: 20, color: '#fa8c16' }}
                                      />
                                    </Col>
                                    <Col span={6}>
                                      <Statistic
                                        title="涉及类总数"
                                        value={new Set([...protegeProperties.map((p: any) => p.sourceType), ...protegeProperties.map((p: any) => p.targetType)].filter(Boolean)).size}
                                        valueStyle={{ fontSize: 20, color: '#722ed1' }}
                                      />
                                    </Col>
                                  </Row>
                                </Card>
                              )}

                              {/* 按起始类分组的关系视图 */}
                              {protegeProperties.length > 0 && (() => {
                                const groupedBySource: Record<string, any[]> = {};
                                protegeProperties.forEach((prop: any) => {
                                  const src = prop.sourceType || '未指定';
                                  if (!groupedBySource[src]) groupedBySource[src] = [];
                                  groupedBySource[src].push(prop);
                                });
                                return (
                                  <Collapse
                                    size="small"
                                    defaultActiveKey={Object.keys(groupedBySource).slice(0, 5)}
                                    style={{ marginBottom: 12 }}
                                    items={Object.entries(groupedBySource).map(([sourceIri, rels]: [string, any[]], idx: number) => {
                                      const srcClass = protegeClasses.find((c: any) => c.iri === sourceIri || c.label === sourceIri);
                                      const srcLabel = srcClass?.label || sourceIri?.split('/').pop() || sourceIri;
                                      const outDegree = rels.length;
                                      const inDegree = protegeProperties.filter((p: any) => p.targetType === sourceIri).length;
                                      return {
                                        key: `group-${idx}`,
                                        label: (
                                          <Space>
                                            <Tag color={NODE_COLORS[protegeClasses.indexOf(srcClass) % NODE_COLORS.length]}>{srcLabel}</Tag>
                                            <Text type="secondary" style={{ fontSize: 11 }}>出度: {outDegree}</Text>
                                            <Text type="secondary" style={{ fontSize: 11 }}>入度: {inDegree}</Text>
                                          </Space>
                                        ),
                                        children: (
                                          <Table
                                            size="small"
                                            bordered
                                            dataSource={rels.map((r: any, rIdx: number) => ({
                                              ...r,
                                              _rKey: `${sourceIri}-${rIdx}`,
                                            }))}
                                            rowKey="_rKey"
                                            pagination={{ size: 'small', showSizeChanger: false, pageSize: 10, showTotal: (total) => `共 ${total} 条` }}
                                            columns={[
                                              {
                                                title: '起始类', dataIndex: 'sourceType', key: 'src', width: 160,
                                                render: (text: string) => {
                                                  const c = protegeClasses.find((cls: any) => cls.iri === text || cls.label === text);
                                                  return c ? <Tag color={NODE_COLORS[protegeClasses.indexOf(c) % NODE_COLORS.length]}>{c.label}</Tag> : <Text style={{ fontSize: 12 }}>{text || '-'}</Text>;
                                                },
                                              },
                                              {
                                                title: '关系', key: 'relation', width: 180,
                                                render: (_: any, record: any) => (
                                                  <Space>
                                                    <ArrowRightOutlined style={{ color: '#1677ff' }} />
                                                    <Tag color="purple">{record.label || '-'}</Tag>
                                                  </Space>
                                                ),
                                              },
                                              {
                                                title: '目标类', dataIndex: 'targetType', key: 'tgt', width: 160,
                                                render: (text: string) => {
                                                  const c = protegeClasses.find((cls: any) => cls.iri === text || cls.label === text);
                                                  return c ? <Tag color={NODE_COLORS[protegeClasses.indexOf(c) % NODE_COLORS.length]}>{c.label}</Tag> : <Text style={{ fontSize: 12 }}>{text || '-'}</Text>;
                                                },
                                              },
                                              {
                                                title: 'IRI', dataIndex: 'iri', key: 'iri', ellipsis: true,
                                                render: (text: string) => <Tooltip title={text}><Text copyable style={{ fontSize: 11 }}>{text}</Text></Tooltip>,
                                              },
                                              {
                                                title: '描述', dataIndex: 'description', key: 'desc', ellipsis: true,
                                                render: (text: string) => <Text type="secondary" style={{ fontSize: 11 }}>{text || '-'}</Text>,
                                              },
                                              {
                                                title: '操作', key: 'actions', width: 140,
                                                render: (_: any, record: any) => (
                                                  <Space size="small">
                                                    <Button size="small" type="link" onClick={() => { setSelectedEdge(record); handleEditLink(); }}>编辑</Button>
                                                    <Popconfirm title={`确认删除关系「${record.label}」？`} onConfirm={() => handleDeleteLinkById(record.id)} okText="删除" cancelText="取消">
                                                      <Button size="small" type="link" danger>删除</Button>
                                                    </Popconfirm>
                                                  </Space>
                                                ),
                                              },
                                            ]}
                                          />
                                        ),
                                      };
                                    })}
                                  />
                                );
                              })()}

                            </div>
                          ),
                        },
                        {
                          key: 'dataProperties',
                          label: <span><DatabaseOutlined /> 数据属性 (DatatypeProperty)</span>,
                          children: (
                            <div>
                              <div style={{ marginBottom: 12, display: 'flex', justifyContent: 'space-between' }}>
                                <Text type="secondary">管理本体的 OWL 数据属性（DatatypeProperty），定义类到 XML Schema 数据类型的属性</Text>
                                <Button size="small" type="primary" icon={<PlusOutlined />} onClick={handleAddDataProperty}>添加数据属性</Button>
                              </div>
                              {(() => {
                                const groupedByDomain: Record<string, { cls: any; props: any[] }> = {};
                                (protegeClasses || []).forEach((cls: any) => {
                                  if (cls.propertiesJson) {
                                    try {
                                      const props = typeof cls.propertiesJson === 'string' ? JSON.parse(cls.propertiesJson) : cls.propertiesJson;
                                      if (props && props.length > 0) {
                                        groupedByDomain[cls.id] = { cls, props };
                                      }
                                    } catch { /* ignore */ }
                                  }
                                });
                                const domainKeys = Object.keys(groupedByDomain);
                                if (domainKeys.length === 0) {
                                  return <Empty description="暂无数据属性" image={Empty.PRESENTED_IMAGE_SIMPLE} />;
                                }
                                const totalProps = domainKeys.reduce((sum, k) => sum + groupedByDomain[k].props.length, 0);
                                return (
                                  <>
                                    <div style={{ marginBottom: 8 }}>
                                      <Text type="secondary" style={{ fontSize: 12 }}>共 <Text strong>{domainKeys.length}</Text> 个类，<Text strong>{totalProps}</Text> 个数据属性</Text>
                                    </div>
                                    <Collapse
                                      size="small"
                                      defaultActiveKey={domainKeys.slice(0, 5)}
                                      items={domainKeys.map((classId, idx) => {
                                        const { cls, props } = groupedByDomain[classId];
                                        const colorIdx = protegeClasses.indexOf(cls);
                                        return {
                                          key: classId,
                                          label: (
                                            <Space>
                                              <Tag color={NODE_COLORS[colorIdx % NODE_COLORS.length]}>{cls.label || cls.iri?.split('/').pop()}</Tag>
                                              <Text type="secondary" style={{ fontSize: 11 }}>{props.length} 个属性</Text>
                                            </Space>
                                          ),
                                          children: (
                                            <Table
                                              size="small"
                                              bordered
                                              dataSource={props.map((p: any, pIdx: number) => ({ ...p, _key: `${classId}-${pIdx}` }))}
                                              rowKey="_key"
                                              pagination={false}
                                              columns={[
                                                {
                                                  title: '属性名称', dataIndex: 'label', key: 'label', width: 160,
                                                  render: (text: string) => <Tag color="cyan">{text || '-'}</Tag>,
                                                },
                                                {
                                                  title: 'IRI', dataIndex: 'iri', key: 'iri', ellipsis: true,
                                                  render: (text: string) => <Tooltip title={text}><Text copyable style={{ fontSize: 12 }}>{text}</Text></Tooltip>,
                                                },
                                                {
                                                  title: '值域 (Range)', dataIndex: 'range', key: 'range', width: 140,
                                                  render: (text: string) => {
                                                    if (!text) return <Tag>xsd:string</Tag>;
                                                    return <Tag color="volcano">{text.replace(/^xsd:/, 'xsd:')}</Tag>;
                                                  },
                                                },
                                                {
                                                  title: '描述', dataIndex: 'description', key: 'desc', ellipsis: true,
                                                  render: (text: string) => <Text type="secondary" style={{ fontSize: 12 }}>{text || '-'}</Text>,
                                                },
                                                {
                                                  title: '操作', key: 'actions', width: 100,
                                                  render: () => (
                                                    <Text type="secondary" style={{ fontSize: 12 }}>通过类编辑</Text>
                                                  ),
                                                },
                                              ]}
                                            />
                                          ),
                                        };
                                      })}
                                    />
                                  </>
                                );
                              })()}
                            </div>
                          ),
                        },
                        {
                          key: 'subClassOf',
                          label: <span><ApartmentOutlined /> 继承类 (subClassOf)</span>,
                          children: (
                            <div>
                              <div style={{ marginBottom: 12, display: 'flex', justifyContent: 'space-between' }}>
                                <Text type="secondary">管理本体的 OWL 类继承关系（rdfs:subClassOf），定义类之间的父子层级结构</Text>
                                <Button size="small" type="primary" icon={<PlusOutlined />} onClick={handleAddSubClassOf}>添加继承关系</Button>
                              </div>
                              {(() => {
                                // 从 protegeClasses 中提取所有有 parentIri 的继承关系
                                const subClassOfList = (protegeClasses || [])
                                  .filter((cls: any) => cls.parentIri)
                                  .map((cls: any) => {
                                    const parent = protegeClasses.find((c: any) => c.iri === cls.parentIri);
                                    return {
                                      key: cls.id,
                                      childId: cls.id,
                                      childIri: cls.iri,
                                      childLabel: cls.label || cls.iri?.split('/').pop() || '-',
                                      parentId: parent?.id || '',
                                      parentIri: cls.parentIri,
                                      parentLabel: parent?.label || cls.parentIri?.split('/').pop() || '-',
                                      childDescription: cls.description || '',
                                      parentDescription: parent?.description || '',
                                    };
                                  });
                                if (subClassOfList.length === 0) {
                                  return <Empty description="暂无继承关系" image={Empty.PRESENTED_IMAGE_SIMPLE} />;
                                }
                                return (
                                  <>
                                    <div style={{ marginBottom: 8 }}>
                                      <Text type="secondary" style={{ fontSize: 12 }}>共 <Text strong>{subClassOfList.length}</Text> 条继承关系 (rdfs:subClassOf)</Text>
                                    </div>
                                    <Table
                                      size="small"
                                      bordered
                                      dataSource={subClassOfList}
                                      rowKey="key"
                                      pagination={{ size: 'small', showSizeChanger: false, pageSize: 10, showTotal: (total) => `共 ${total} 条` }}
                                      scroll={{ y: 420 }}
                                      columns={[
                                        {
                                          title: '序号', key: 'index', width: 60, align: 'center',
                                          render: (_: any, __: any, index: number) => index + 1,
                                        },
                                        {
                                          title: '子类 (SubClass)', key: 'child', width: 180,
                                          render: (_: any, record: any) => {
                                            const colorIdx = protegeClasses.findIndex((c: any) => c.iri === record.childIri);
                                            return (
                                              <Tooltip title={record.childDescription || record.childIri}>
                                                <Tag color={NODE_COLORS[colorIdx % NODE_COLORS.length]}>{record.childLabel}</Tag>
                                              </Tooltip>
                                            );
                                          },
                                        },
                                        {
                                          title: 'IRI', key: 'childIri', width: 200, ellipsis: true,
                                          render: (_: any, record: any) => (
                                            <Tooltip title={record.childIri}><Text copyable style={{ fontSize: 12 }}>{record.childIri}</Text></Tooltip>
                                          ),
                                        },
                                        {
                                          title: '继承关系', key: 'relation', width: 100, align: 'center',
                                          render: () => (
                                            <Space>
                                              <ArrowRightOutlined style={{ color: '#722ed1' }} />
                                              <Text strong style={{ color: '#722ed1', fontSize: 12 }}>rdfs:subClassOf</Text>
                                            </Space>
                                          ),
                                        },
                                        {
                                          title: '父类 (SuperClass)', key: 'parent', width: 180,
                                          render: (_: any, record: any) => {
                                            const colorIdx = protegeClasses.findIndex((c: any) => c.iri === record.parentIri);
                                            return (
                                              <Tooltip title={record.parentDescription || record.parentIri}>
                                                <Tag color={NODE_COLORS[colorIdx % NODE_COLORS.length]}>{record.parentLabel}</Tag>
                                              </Tooltip>
                                            );
                                          },
                                        },
                                        {
                                          title: '父类 IRI', key: 'parentIri', ellipsis: true,
                                          render: (_: any, record: any) => (
                                            <Tooltip title={record.parentIri}><Text copyable style={{ fontSize: 12 }}>{record.parentIri}</Text></Tooltip>
                                          ),
                                        },
                                        {
                                          title: '操作', key: 'actions', width: 100, align: 'center',
                                          render: (_: any, record: any) => (
                                            <Button size="small" type="link" danger onClick={() => handleDeleteSubClassOf(record)}>删除</Button>
                                          ),
                                        },
                                      ]}
                                    />
                                  </>
                                );
                              })()}
                            </div>
                          ),
                        },
                        {
                          key: 'rules',
                          label: <span><ThunderboltOutlined /> 业务规则 (Rule)</span>,
                          children: (
                            <div>
                              <div style={{ marginBottom: 12, display: 'flex', justifyContent: 'space-between' }}>
                                <Text type="secondary">管理本体的业务规则，包括条件规则、事件规则、时序规则和组合规则</Text>
                                <Button size="small" type="primary" icon={<PlusOutlined />} onClick={handleAddRule}>添加规则</Button>
                              </div>
                              <Table
                                size="small"
                                bordered
                                loading={rulesLoading}
                                dataSource={protegeRules}
                                rowKey="id"
                                pagination={{ size: 'small', showSizeChanger: false, pageSize: 10, showTotal: (total) => `共 ${total} 条` }}
                                scroll={{ y: 420 }}
                                columns={[
                                  {
                                    title: '规则名称', dataIndex: 'name', key: 'name', width: 180,
                                    render: (text: string) => <Text strong>{text || '-'}</Text>,
                                  },
                                  {
                                    title: '类型', dataIndex: 'type', key: 'type', width: 100,
                                    render: (text: string) => {
                                      const map: Record<string, { label: string; color: string }> = {
                                        CONDITION: { label: '条件规则', color: 'blue' },
                                        EVENT: { label: '事件规则', color: 'orange' },
                                        TEMPORAL: { label: '时序规则', color: 'purple' },
                                        COMPOSITE: { label: '组合规则', color: 'cyan' },
                                        SWRL: { label: 'SWRL规则', color: 'geekblue' },
                                      };
                                      const info = map[text] || { label: text, color: 'default' };
                                      return <Tag color={info.color}>{info.label}</Tag>;
                                    },
                                  },
                                  {
                                    title: '优先级', dataIndex: 'priority', key: 'priority', width: 80,
                                    render: (text: string) => {
                                      const map: Record<string, { label: string; color: string }> = {
                                        CRITICAL: { label: '严重', color: 'red' },
                                        HIGH: { label: '高', color: 'orange' },
                                        MEDIUM: { label: '中', color: 'blue' },
                                        LOW: { label: '低', color: 'default' },
                                      };
                                      const info = map[text] || { label: text, color: 'default' };
                                      return <Tag color={info.color}>{info.label}</Tag>;
                                    },
                                  },
                                  {
                                    title: '状态', dataIndex: 'status', key: 'status', width: 80,
                                    render: (text: string, record: any) => {
                                      const map: Record<string, { label: string; color: string }> = {
                                        DRAFT: { label: '草稿', color: 'default' },
                                        ACTIVE: { label: '已激活', color: 'success' },
                                        DEPRECATED: { label: '已弃用', color: 'error' },
                                      };
                                      const info = map[text] || { label: text, color: 'default' };
                                      return (
                                        <Tag
                                          color={info.color}
                                          style={{ cursor: 'pointer' }}
                                          onClick={() => handleToggleRuleStatus(record)}
                                        >
                                          {info.label}
                                        </Tag>
                                      );
                                    },
                                  },
                                  {
                                    title: '置信度', dataIndex: 'confidence', key: 'confidence', width: 70,
                                    render: (val: number) => val != null ? <Text style={{ fontSize: 12 }}>{(val * 100).toFixed(0)}%</Text> : '-',
                                  },
                                  {
                                    title: 'SWRL 规则', dataIndex: 'swrlRule', key: 'swrlRule', ellipsis: true,
                                    render: (text: string) => {
                                      if (!text) return <Text type="secondary" style={{ fontSize: 12 }}>-</Text>;
                                      return (
                                        <Tooltip
                                          title={
                                            <pre style={{ margin: 0, fontSize: 11, maxHeight: 300, overflow: 'auto', whiteSpace: 'pre-wrap', wordBreak: 'break-all' }}>
                                              {text}
                                            </pre>
                                          }
                                        >
                                          <Text code copyable={{ text }} style={{ fontSize: 11 }}>
                                            {text.length > 80 ? text.substring(0, 80) + '...' : text}
                                          </Text>
                                        </Tooltip>
                                      );
                                    },
                                  },
                                  {
                                    title: '涉及的类', dataIndex: 'involvedClasses', key: 'involvedClasses', width: 180,
                                    render: (text: string) => {
                                      if (!text) return <Text type="secondary" style={{ fontSize: 12 }}>-</Text>;
                                      try {
                                        const arr = typeof text === 'string' ? JSON.parse(text) : text;
                                        if (Array.isArray(arr) && arr.length > 0) {
                                          return <span>{arr.map((c: string, i: number) => <Tag key={i} color="blue" style={{ fontSize: 11, marginBottom: 2 }}>{c.split('#').pop() || c.split('/').pop() || c}</Tag>)}</span>;
                                        }
                                        return <Text type="secondary" style={{ fontSize: 12 }}>-</Text>;
                                      } catch { return <Text type="secondary" style={{ fontSize: 12 }}>{text}</Text>; }
                                    },
                                  },
                                  {
                                    title: '涉及的数据属性', dataIndex: 'involvedDataProperties', key: 'involvedDataProperties', width: 180,
                                    render: (text: string) => {
                                      if (!text) return <Text type="secondary" style={{ fontSize: 12 }}>-</Text>;
                                      try {
                                        const arr = typeof text === 'string' ? JSON.parse(text) : text;
                                        if (Array.isArray(arr) && arr.length > 0) {
                                          return <span>{arr.map((p: string, i: number) => <Tag key={i} color="green" style={{ fontSize: 11, marginBottom: 2 }}>{p.split('#').pop() || p.split('/').pop() || p}</Tag>)}</span>;
                                        }
                                        return <Text type="secondary" style={{ fontSize: 12 }}>-</Text>;
                                      } catch { return <Text type="secondary" style={{ fontSize: 12 }}>{text}</Text>; }
                                    },
                                  },
                                  {
                                    title: '条件', dataIndex: 'conditionJson', key: 'conditionJson', ellipsis: true,
                                    render: (text: string) => {
                                      if (!text) return <Text type="secondary" style={{ fontSize: 12 }}>-</Text>;
                                      try {
                                        const obj = JSON.parse(text);
                                        return <Tooltip title={JSON.stringify(obj, null, 2)}><Text style={{ fontSize: 12 }} ellipsis>{{ ...obj, _preview: '点击查看' }.toString()}</Text></Tooltip>;
                                      } catch {
                                        return <Text type="secondary" style={{ fontSize: 12 }} ellipsis>{text}</Text>;
                                      }
                                    },
                                  },
                                  {
                                    title: '操作', key: 'actions', width: 160,
                                    render: (_: any, record: any) => (
                                      <Space size="small">
                                        <Button size="small" type="link" onClick={() => handleEditRule(record)}>编辑</Button>
                                        <Button size="small" type="link" onClick={() => handleToggleRuleStatus(record)}>
                                          {record.status === 'ACTIVE' ? '停用' : '激活'}
                                        </Button>
                                        <Popconfirm title={`确认删除规则「${record.name}」？`} onConfirm={() => handleDeleteRule(record.id)} okText="删除" cancelText="取消">
                                          <Button size="small" type="link" danger>删除</Button>
                                        </Popconfirm>
                                      </Space>
                                    ),
                                  },
                                ]}
                              />
                            </div>
                          ),
                        },
                        {
                          key: 'individuals',
                          label: <span><UserOutlined /> 个体 (Individual)</span>,
                          children: (
                            <div>
                              <div style={{ marginBottom: 12 }}>
                                <Text type="secondary">管理本体的 OWL 命名个体（Named Individual），个体是类的具体实例</Text>
                              </div>
                              <div style={{ marginBottom: 8 }}>
                                <Text type="secondary" style={{ fontSize: 12 }}>共 <Text strong>{protegeIndividuals.length}</Text> 个个体</Text>
                              </div>
                              {protegeIndividuals.length > 0 ? (
                                <Table
                                  size="small"
                                  bordered
                                  dataSource={protegeIndividuals.map((ind: any, idx: number) => ({ ...ind, key: idx }))}
                                  pagination={{ size: 'small', showSizeChanger: false, pageSize: 20, showTotal: (total) => `共 ${total} 条` }}
                                  scroll={{ y: 420 }}
                                  columns={[
                                    {
                                      title: 'IRI', dataIndex: 'iri', key: 'iri', ellipsis: true,
                                      render: (text: string) => <Text code style={{ fontSize: 11 }}>{text}</Text>,
                                    },
                                    {
                                      title: '标签', dataIndex: 'label', key: 'label', width: 150,
                                      render: (text: string) => <Text strong>{text || '-'}</Text>,
                                    },
                                    {
                                      title: '所属类', dataIndex: 'types', key: 'types', width: 250,
                                      render: (types: string[]) => {
                                        if (!types || types.length === 0) return <Text type="secondary">-</Text>;
                                        return <span>{types.map((t: string, i: number) => <Tag key={i} color="blue" style={{ fontSize: 11, marginBottom: 2 }}>{t.split('#').pop() || t.split('/').pop() || t}</Tag>)}</span>;
                                      },
                                    },
                                  ]}
                                />
                              ) : (
                                <Empty description="当前本体未定义任何个体（Named Individual），可通过 Markdown 自动提取或编辑 TTL 文件添加个体" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                              )}
                            </div>
                          ),
                        },
                        {
                          key: 'graph',
                          label: <span><TableOutlined /> 本体可视化</span>,
                          children: (
                            <div>
                              <div style={{ marginBottom: 12, display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                                <Text type="secondary">
                                  以{protegeViewMode === 'mindmap' ? '思维导图' : '图形'}方式浏览本体模型的类层次结构和对象属性关系（点击节点/边查看详情）
                                </Text>
                                <Space>
                                  <Segmented
                                    size="small"
                                    value={protegeViewMode}
                                    onChange={(v) => setProtegeViewMode(v as 'graph' | 'mindmap')}
                                    options={[
                                      { label: <span><TableOutlined /> 本体视图</span>, value: 'graph' },
                                      { label: <span><ApartmentOutlined /> 思维导图</span>, value: 'mindmap' },
                                    ]}
                                  />
                                  <Button
                                    size="small"
                                    icon={<DownloadOutlined />}
                                    onClick={handleExportProtegeGraph}
                                    disabled={protegeClasses.length === 0}
                                  >
                                    导出本体视图
                                  </Button>
                                  <Button
                                    size="small"
                                    icon={<DownloadOutlined />}
                                    onClick={handleExportProtegeMindmap}
                                    disabled={protegeClasses.length === 0}
                                  >
                                    导出思维导图
                                  </Button>
                                  <Button size="small" icon={<PlusOutlined />} onClick={handleAddClass}>添加类</Button>
                                  <Button size="small" icon={<PlusOutlined />} onClick={handleAddLink}>添加关系</Button>
                                </Space>
                              </div>
                              <Spin spinning={protegeLoading}>
                                <Row gutter={16}>
                                  <Col span={selectedNode || selectedEdge ? 16 : 24}>
                                    <div style={{ position: 'relative' }}>
                                      {/* 图例 */}
                                      <div style={{
                                        position: 'absolute', top: 8, right: 8, zIndex: 10,
                                        background: 'rgba(255,255,255,0.92)', borderRadius: 6,
                                        padding: '6px 12px', fontSize: 12, display: 'flex', gap: 14, alignItems: 'center',
                                        boxShadow: '0 1px 4px rgba(0,0,0,0.1)',
                                      }}>
                                        <span style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
                                          <svg width="14" height="14"><circle cx="7" cy="7" r="6" fill="#fff" stroke="#1677ff" strokeWidth="2" /></svg>
                                          <span style={{ color: '#555' }}>对象</span>
                                        </span>
                                        <span style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
                                          <svg width="22" height="14"><line x1="2" y1="7" x2="20" y2="7" stroke="#666" strokeWidth="1.5" /><polygon points="18,4 22,7 18,10" fill="#666" /></svg>
                                          <span style={{ color: '#555' }}>对象关系</span>
                                        </span>
                                        <span style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
                                          <svg width="22" height="14"><line x1="2" y1="7" x2="20" y2="7" stroke="#888" strokeWidth="1.2" strokeDasharray="4,3" /></svg>
                                          <span style={{ color: '#555' }}>继承</span>
                                        </span>
                                      </div>
                                      {/* 缩放控制 */}
                                      <div style={{
                                        position: 'absolute', bottom: 12, right: 12, zIndex: 10,
                                        background: 'rgba(255,255,255,0.92)', borderRadius: 6,
                                        padding: '4px 8px', display: 'flex', gap: 4, alignItems: 'center',
                                        boxShadow: '0 1px 4px rgba(0,0,0,0.1)',
                                      }}>
                                        <Button size="small" icon={<PlusOutlined />} onClick={handleZoomIn} title="放大" />
                                        <Text style={{ fontSize: 12, minWidth: 40, textAlign: 'center' }}>{Math.round(graphZoom * 100)}%</Text>
                                        <Button size="small" icon={<MinusOutlined />} onClick={handleZoomOut} title="缩小" />
                                        <Button size="small" onClick={handleZoomReset} title="重置">重置</Button>
                                      </div>
                                      {/* 画布容器 - 使用 overflow:hidden 依赖 G6 内置拖拽和缩放 */}
                                      <div
                                        style={{
                                          position: 'relative',
                                          width: '100%', height: 650, border: '1px solid #f0f0f0',
                                          borderRadius: 8, background: '#fafafa', overflow: 'hidden',
                                        }}
                                      >
                                        {/* 连线模式提示条 */}
                                        {edgeCreating && contextMenuNode && (
                                          <div style={{
                                            position: 'absolute',
                                            top: 8,
                                            left: '50%',
                                            transform: 'translateX(-50%)',
                                            zIndex: 100,
                                            background: '#1677ff',
                                            color: '#fff',
                                            padding: '6px 16px',
                                            borderRadius: 4,
                                            fontSize: 13,
                                            display: 'flex',
                                            alignItems: 'center',
                                            gap: 8,
                                            boxShadow: '0 2px 6px rgba(22,119,255,0.3)',
                                          }}>
                                            <LinkOutlined />
                                            <span>
                                              连线模式：请从选中节点拖拽到目标节点以创建关系
                                            </span>
                                            <Button
                                              size="small"
                                              type="text"
                                              style={{ color: '#fff', marginLeft: 8 }}
                                              onClick={() => {
                                                // 清除源节点的选中状态
                                                if (protegeGraphInstRef.current && contextMenuNode?.id) {
                                                  try {
                                                    protegeGraphInstRef.current.setElementState(contextMenuNode.id, 'selected', false);
                                                  } catch {}
                                                }
                                                setEdgeCreating(false);
                                                setContextMenuNode(null);
                                              }}
                                            >
                                              取消
                                            </Button>
                                          </div>
                                        )}
                                        <div
                                          ref={protegeGraphRef}
                                          id="protege-graph-container-inner"
                                          style={{
                                            width: '100%',
                                            height: '100%',
                                          }}
                                        />
                                      </div>
                                    </div>
                                  </Col>
                                  {(selectedNode || selectedEdge) && (
                                    <Col span={8}>
                                      {selectedNode && (
                                        <Card
                                          size="small"
                                          title={
                                            <Space>
                                              <Tag color={selectedNode.color || NODE_COLORS[selectedNode.colorIndex % NODE_COLORS.length]}>
                                                {selectedNode.label || '未命名类'}
                                              </Tag>
                                              <span style={{ fontSize: 12, color: '#888' }}>对象类型</span>
                                            </Space>
                                          }
                                          extra={
                                            <Space>
                                              <Button size="small" type="link" icon={<EditOutlined />} onClick={handleEditClass}>编辑</Button>
                                              <Popconfirm title="确认删除该对象类型？" onConfirm={handleDeleteClass} okText="删除" cancelText="取消">
                                                <Button size="small" type="link" danger icon={<DeleteOutlined />}>删除</Button>
                                              </Popconfirm>
                                            </Space>
                                          }
                                          style={{ marginBottom: 12 }}
                                        >
                                          <Descriptions size="small" column={1}>
                                            <Descriptions.Item label="IRI">
                                              <Tooltip title={selectedNode.iri}>
                                                <Text copyable style={{ fontSize: 12, maxWidth: 180, display: 'inline-block', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                                                  {selectedNode.iri}
                                                </Text>
                                              </Tooltip>
                                            </Descriptions.Item>
                                            <Descriptions.Item label="名称">{selectedNode.label || '-'}</Descriptions.Item>
                                            {selectedNode.parentIri && (
                                              <Descriptions.Item label="父类">
                                                <Tooltip title={selectedNode.parentIri}>
                                                  <Text style={{ fontSize: 12 }}>{selectedNode.parentIri?.split('/').pop()}</Text>
                                                </Tooltip>
                                              </Descriptions.Item>
                                            )}
                                            <Descriptions.Item label="描述">{selectedNode.description || '-'}</Descriptions.Item>
                                          </Descriptions>
                                        </Card>
                                      )}
                                      {selectedEdge && (
                                        <Card
                                          size="small"
                                          title={
                                            <Space>
                                              <LinkOutlined />
                                              <span>{selectedEdge.label || '未命名关系'}</span>
                                              <span style={{ fontSize: 12, color: '#888' }}>对象属性</span>
                                            </Space>
                                          }
                                          extra={
                                            <Space>
                                              <Button size="small" type="link" icon={<EditOutlined />} onClick={handleEditLink}>编辑</Button>
                                              <Popconfirm title="确认删除该关系？" onConfirm={handleDeleteLink} okText="删除" cancelText="取消">
                                                <Button size="small" type="link" danger icon={<DeleteOutlined />}>删除</Button>
                                              </Popconfirm>
                                            </Space>
                                          }
                                          style={{ marginBottom: 12 }}
                                        >
                                          <Descriptions size="small" column={1}>
                                            <Descriptions.Item label="IRI">
                                              <Tooltip title={selectedEdge.iri}>
                                                <Text copyable style={{ fontSize: 12, maxWidth: 180, display: 'inline-block', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                                                  {selectedEdge.iri}
                                                </Text>
                                              </Tooltip>
                                            </Descriptions.Item>
                                            <Descriptions.Item label="名称">{selectedEdge.label || '-'}</Descriptions.Item>
                                            <Descriptions.Item label="定义域">{selectedEdge.sourceType || '-'}</Descriptions.Item>
                                            <Descriptions.Item label="值域">{selectedEdge.targetType || '-'}</Descriptions.Item>
                                            <Descriptions.Item label="描述">{selectedEdge.description || '-'}</Descriptions.Item>
                                          </Descriptions>
                                        </Card>
                                      )}
                                    </Col>
                                  )}
                                </Row>
                              </Spin>
                            </div>
                          ),
                        },
                      ]}
                    />
                  </div>
                ),
              },
              {
                key: 'reasoning',
                label: (
                  <span>
                    <ApiOutlined />
                    Jena SPARQL 验证
                  </span>
                ),
                children: (
                  <div>
                    <Alert
                      type="info"
                      showIcon
                      message="将 TTL 文件加载到 Jena TDB2 持久化存储，执行交互式 SPARQL 查询验证"
                      style={{ marginBottom: 12 }}
                    />
                    <Space style={{ marginBottom: 16 }}>
                      <Button
                        type="primary"
                        icon={<ApiOutlined />}
                        onClick={handleInstantiate}
                      >
                        加载到 Jena 推理引擎
                      </Button>
                      <Button
                        icon={<DownloadOutlined />}
                        onClick={handleExportForProtege}
                      >
                        导出 TTL
                      </Button>
                    </Space>

                    {instantiateResult && (
                      <Alert
                        type={instantiateResult.success ? 'success' : 'error'}
                        showIcon
                        message={instantiateResult.message}
                        style={{ marginBottom: 16 }}
                      />
                    )}

                    <Divider orientation="left" style={{ fontSize: 13 }}>SPARQL 交互式查询</Divider>
                    <Input.TextArea
                      value={sparqlQuery}
                      onChange={e => setSparqlQuery(e.target.value)}
                      placeholder={`示例 SPARQL 查询：\nPREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\nPREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\nPREFIX owl: <http://www.w3.org/2002/07/owl#>\n\nSELECT ?class ?label WHERE {\n  ?class a owl:Class .\n  OPTIONAL { ?class rdfs:label ?label }\n} LIMIT 50`}
                      style={{
                        fontFamily: 'Consolas, Monaco, "Courier New", monospace',
                        fontSize: 12,
                        marginBottom: 12,
                      }}
                      autoSize={{ minRows: 6, maxRows: 12 }}
                    />
                    <Space style={{ marginBottom: 16 }}>
                      <Button
                        type="primary"
                        loading={sparqlLoading}
                        onClick={handleRunSparql}
                        disabled={!instantiateResult?.success}
                      >
                        执行查询
                      </Button>
                      {!instantiateResult?.success && (
                        <Text type="secondary" style={{ fontSize: 12 }}>请先加载到 Jena 推理引擎</Text>
                      )}
                    </Space>

                    {sparqlLoading && (
                      <div style={{ textAlign: 'center', padding: 20 }}><Spin tip="查询中..."><div style={{ padding: 20 }}>查询中...</div></Spin></div>
                    )}

                    {sparqlResult && !sparqlLoading && (
                      <div>
                        {sparqlResult.error ? (
                          <Alert type="error" showIcon message="查询失败" description={sparqlResult.message} />
                        ) : sparqlResult.variables && sparqlResult.variables.length > 0 ? (
                          <Table
                            size="small"
                            bordered
                            dataSource={(sparqlResult.bindings || sparqlResult.results || []).map((row: any, idx: number) => ({ ...row, _idx: idx }))}
                            columns={(sparqlResult.variables || []).map((v: string) => ({
                              title: v,
                              dataIndex: v,
                              key: v,
                              ellipsis: true,
                              width: 200,
                            }))}
                            rowKey="_idx"
                            scroll={{ x: 'max-content' }}
                            pagination={{ pageSize: 20, size: 'small' }}
                            style={{ fontSize: 12 }}
                          />
                        ) : (
                          <Empty description="查询无结果" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                        )}
                      </div>
                    )}
                  </div>
                ),
              },
            ]}
          />
        )}
      </Modal>

      {/* TTL 查看 Modal */}
      <Modal
        open={ttlVisible}
        title="TTL 内容"
        width="80%"
        onCancel={() => { setTtlVisible(false); setTtlContent(''); }}
        footer={[
          <Button key="close" onClick={() => { setTtlVisible(false); setTtlContent(''); }}>关闭</Button>,
          <Button key="copy" icon={<CopyOutlined />} onClick={() => { navigator.clipboard.writeText(ttlContent); message.success('已复制'); }}>复制</Button>,
        ]}
      >
        {ttlLoading ? <div style={{ textAlign: 'center', padding: 40 }}><Spin /></div> : (
          <pre style={{
            background: '#1e1e1e', color: '#d4d4d4', padding: 16, borderRadius: 8,
            fontSize: 12, lineHeight: 1.6, maxHeight: '60vh', overflow: 'auto',
            fontFamily: 'Consolas, Monaco, "Courier New", monospace',
          }}>
            {ttlContent}
          </pre>
        )}
      </Modal>

      {/* TTL 在线编辑 Modal */}
      <Modal
        open={editTtlVisible}
        title={
          <Space>
            <EditOutlined />
            <span>在线编辑 TTL 文件</span>
          </Space>
        }
        width="80%"
        maskClosable={false}
        onCancel={() => { if (!editTtlSaving) { setEditTtlVisible(false); setEditTtlContent(''); } }}
        footer={[
          <Button key="cancel" onClick={() => { setEditTtlVisible(false); setEditTtlContent(''); }} disabled={editTtlSaving}>取消</Button>,
          <Button key="save" type="primary" icon={<SaveOutlined />} loading={editTtlSaving} onClick={handleSaveEditTtl}>
            保存
          </Button>,
        ]}
      >
        {editTtlLoading ? <div style={{ textAlign: 'center', padding: 40 }}><Spin /></div> : (
          <Input.TextArea
            value={editTtlContent}
            onChange={e => setEditTtlContent(e.target.value)}
            style={{
              fontFamily: 'Consolas, Monaco, "Courier New", monospace',
              fontSize: 13,
              lineHeight: 1.6,
            }}
            autoSize={{ minRows: 20, maxRows: 35 }}
            placeholder="TTL 文件内容"
          />
        )}
      </Modal>

      {/* 编辑对象类型 Modal */}
      <Modal
        open={editClassModalVisible}
        title="编辑对象类型"
        onCancel={() => setEditClassModalVisible(false)}
        onOk={handleSaveEditClass}
        confirmLoading={editClassSaving}
        destroyOnHidden
      >
        <Form form={form} layout="vertical">
          <Form.Item name="iri" label="IRI" rules={[{ required: true, message: '请输入 IRI' }]}>
            <Input placeholder="http://example.org/ontology#ClassName" />
          </Form.Item>
          <Form.Item name="label" label="名称（标签）" rules={[{ required: true, message: '请输入名称' }]}>
            <Input placeholder="类名称" />
          </Form.Item>
          <Form.Item name="parentIri" label="父类 IRI">
            <Select
              allowClear
              placeholder="选择父类（留空表示顶级类）"
              options={protegeClasses
                .filter((c: any) => c.iri !== selectedNode?.iri && c.id !== selectedNode?.id)
                .map((c: any) => ({ label: c.label || c.iri?.split('/').pop(), value: c.iri || c.id }))
              }
            />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea rows={3} placeholder="类的描述信息" />
          </Form.Item>
        </Form>
      </Modal>

      {/* 添加对象类型 Modal */}
      <Modal
        open={addClassModalVisible}
        title="添加对象类型"
        onCancel={() => setAddClassModalVisible(false)}
        onOk={handleSaveAddClass}
        confirmLoading={editClassSaving}
        destroyOnHidden
      >
        <Form form={form} layout="vertical">
          <Form.Item name="iri" label="IRI" rules={[{ required: true, message: '请输入 IRI' }]}>
            <Input placeholder="http://example.org/ontology#NewClass" />
          </Form.Item>
          <Form.Item name="label" label="名称（标签）" rules={[{ required: true, message: '请输入名称' }]}>
            <Input placeholder="类名称" />
          </Form.Item>
          <Form.Item name="parentIri" label="父类 IRI">
            <Select
              allowClear
              placeholder="选择父类（留空表示顶级类）"
              options={protegeClasses.map((c: any) => ({
                label: c.label || c.iri?.split('/').pop(),
                value: c.iri || c.id,
              }))}
            />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea rows={3} placeholder="类的描述信息" />
          </Form.Item>
        </Form>
      </Modal>

      {/* 编辑关系 Modal */}
      <Modal
        open={editLinkModalVisible}
        title="编辑对象属性（关系）"
        onCancel={() => setEditLinkModalVisible(false)}
        onOk={handleSaveEditLink}
        confirmLoading={editLinkSaving}
        destroyOnHidden
      >
        <Form form={linkForm} layout="vertical">
          <Form.Item name="iri" label="IRI" rules={[{ required: true, message: '请输入 IRI' }]}>
            <Input placeholder="http://example.org/ontology#hasRelation" />
          </Form.Item>
          <Form.Item name="label" label="名称（标签）" rules={[{ required: true, message: '请输入名称' }]}>
            <Input placeholder="关系名称" />
          </Form.Item>
          <Form.Item name="sourceType" label="定义域（Domain）" rules={[{ required: true, message: '请选择定义域' }]}>
            <Select
              placeholder="选择起始类"
              options={protegeClasses.map((c: any) => ({
                label: c.label || c.iri?.split('/').pop(),
                value: c.iri || c.id,
              }))}
            />
          </Form.Item>
          <Form.Item name="targetType" label="值域（Range）" rules={[{ required: true, message: '请选择值域' }]}>
            <Select
              placeholder="选择目标类"
              options={protegeClasses.map((c: any) => ({
                label: c.label || c.iri?.split('/').pop(),
                value: c.iri || c.id,
              }))}
            />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea rows={3} placeholder="关系的描述信息" />
          </Form.Item>
        </Form>
      </Modal>

      {/* 添加关系 Modal */}
      <Modal
        open={addLinkModalVisible}
        title="添加对象属性（关系）"
        onCancel={() => setAddLinkModalVisible(false)}
        onOk={handleSaveAddLink}
        confirmLoading={editLinkSaving}
        destroyOnHidden
      >
        <Form form={linkForm} layout="vertical">
          <Form.Item name="iri" label="IRI" rules={[{ required: true, message: '请输入 IRI' }]}>
            <Input placeholder="http://example.org/ontology#newRelation" />
          </Form.Item>
          <Form.Item name="label" label="名称（标签）" rules={[{ required: true, message: '请输入名称' }]}>
            <Input placeholder="关系名称" />
          </Form.Item>
          <Form.Item name="sourceType" label="定义域（Domain）" rules={[{ required: true, message: '请选择定义域' }]}>
            <Select
              placeholder="选择起始类"
              options={protegeClasses.map((c: any) => ({
                label: c.label || c.iri?.split('/').pop(),
                value: c.iri || c.id,
              }))}
            />
          </Form.Item>
          <Form.Item name="targetType" label="值域（Range）" rules={[{ required: true, message: '请选择值域' }]}>
            <Select
              placeholder="选择目标类"
              options={protegeClasses.map((c: any) => ({
                label: c.label || c.iri?.split('/').pop(),
                value: c.iri || c.id,
              }))}
            />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea rows={3} placeholder="关系的描述信息" />
          </Form.Item>
        </Form>
      </Modal>

      {/* 添加数据属性 Modal */}
      <Modal
        open={addDataPropModalVisible}
        title="添加数据属性（DatatypeProperty）"
        onCancel={() => setAddDataPropModalVisible(false)}
        onOk={handleSaveAddDataProperty}
        confirmLoading={dataPropSaving}
        destroyOnHidden
      >
        <Form form={dataPropForm} layout="vertical">
          <Form.Item name="domainClassId" label="定义域（Domain）— 所属类" rules={[{ required: true, message: '请选择所属类' }]}>
            <Select
              placeholder="选择该数据属性所属的类"
              showSearch
              optionFilterProp="label"
              options={protegeClasses.map((c: any) => ({
                label: c.label || c.iri?.split('/').pop(),
                value: c.id,
              }))}
            />
          </Form.Item>
          <Form.Item name="iri" label="IRI" rules={[{ required: true, message: '请输入 IRI' }]}>
            <Input placeholder="http://example.org/ontology#hasName" />
          </Form.Item>
          <Form.Item name="label" label="属性名称" rules={[{ required: true, message: '请输入属性名称' }]}>
            <Input placeholder="如：名称、年龄、编号" />
          </Form.Item>
          <Form.Item name="range" label="值域（Range）— 数据类型" rules={[{ required: true, message: '请选择数据类型' }]}>
            <Select
              placeholder="选择 XML Schema 数据类型"
              options={[
                { label: 'xsd:string（字符串）', value: 'xsd:string' },
                { label: 'xsd:integer（整数）', value: 'xsd:integer' },
                { label: 'xsd:int（整型）', value: 'xsd:int' },
                { label: 'xsd:float（浮点数）', value: 'xsd:float' },
                { label: 'xsd:double（双精度）', value: 'xsd:double' },
                { label: 'xsd:boolean（布尔）', value: 'xsd:boolean' },
                { label: 'xsd:date（日期）', value: 'xsd:date' },
                { label: 'xsd:dateTime（日期时间）', value: 'xsd:dateTime' },
                { label: 'xsd:anyURI（URI）', value: 'xsd:anyURI' },
                { label: 'xsd:decimal（十进制）', value: 'xsd:decimal' },
                { label: 'xsd:long（长整型）', value: 'xsd:long' },
              ]}
            />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea rows={3} placeholder="属性的描述信息" />
          </Form.Item>
        </Form>
      </Modal>

      {/* 添加继承关系(subClassOf) Modal */}
      <Modal
        open={addSubClassModalVisible}
        title="添加继承关系（rdfs:subClassOf）"
        onCancel={() => setAddSubClassModalVisible(false)}
        onOk={handleSaveAddSubClassOf}
        confirmLoading={subClassSaving}
        destroyOnHidden
      >
        <Form form={subClassForm} layout="vertical">
          <Form.Item name="childIri" label="子类（SubClass）" rules={[{ required: true, message: '请选择子类' }]}>
            <Select
              placeholder="选择需要添加继承关系的子类"
              showSearch
              optionFilterProp="label"
              options={protegeClasses.map((c: any) => ({
                label: c.label || c.iri?.split('/').pop(),
                value: c.iri || c.id,
              }))}
            />
          </Form.Item>
          <Form.Item name="parentIri" label="父类（SuperClass）" rules={[{ required: true, message: '请选择父类' }]}>
            <Select
              placeholder="选择要继承的父类"
              showSearch
              optionFilterProp="label"
              options={protegeClasses.map((c: any) => ({
                label: c.label || c.iri?.split('/').pop(),
                value: c.iri || c.id,
              }))}
            />
          </Form.Item>
        </Form>
        <div style={{ background: '#f6f6f6', borderRadius: 6, padding: '8px 12px', marginTop: 8 }}>
          <Text type="secondary" style={{ fontSize: 12 }}>
            <strong>OWL 2 说明：</strong>在 OWL 2 中，rdfs:subClassOf 声明子类与父类之间的继承关系。
            子类自动继承父类的所有属性和约束。继承关系必须是严格的层次结构（无循环继承）。
          </Text>
        </div>
      </Modal>

      {/* 添加业务规则 Modal */}
      <Modal
        open={addRuleModalVisible}
        title="添加业务规则"
        onCancel={() => setAddRuleModalVisible(false)}
        onOk={handleSaveAddRule}
        confirmLoading={ruleSaving}
        width={680}
        destroyOnHidden
      >
        <Form form={ruleForm} layout="vertical">
          <Form.Item name="name" label="规则名称" rules={[{ required: true, message: '请输入规则名称' }]}>
            <Input placeholder="例：高价值客户识别规则" />
          </Form.Item>
          <Row gutter={12}>
            <Col span={12}>
              <Form.Item name="type" label="规则类型" rules={[{ required: true }]}>
                <Select
                  options={[
                    { label: '条件规则', value: 'CONDITION' },
                    { label: '事件规则', value: 'EVENT' },
                    { label: '时序规则', value: 'TEMPORAL' },
                    { label: '组合规则', value: 'COMPOSITE' },
                    { label: 'SWRL 语义规则', value: 'SWRL' },
                  ]}
                />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="priority" label="优先级">
                <Select
                  options={[
                    { label: '严重', value: 'CRITICAL' },
                    { label: '高', value: 'HIGH' },
                    { label: '中', value: 'MEDIUM' },
                    { label: '低', value: 'LOW' },
                  ]}
                />
              </Form.Item>
            </Col>
          </Row>
          <Form.Item name="swrlRule" label="SWRL 规则表达式">
            <Input.TextArea
              rows={5}
              placeholder={'例：Person(?x) ^ hasAge(?x, ?age) ^ swrlb:greaterThan(?age, 18) -> Adult(?x)\n\n' +
                '语法：Body(?var1) ^ Body(?var2) ... -> Head(?var1)'}
              style={{ fontFamily: 'Consolas, Monaco, "Courier New", monospace', fontSize: 12 }}
            />
          </Form.Item>
          <Form.Item name="conditionJson" label="条件 (JSON)">
            <Input.TextArea rows={3} placeholder='例：{"field": "客户等级", "operator": "==", "value": "VIP"}' style={{ fontFamily: 'monospace', fontSize: 12 }} />
          </Form.Item>
          <Form.Item name="actionJson" label="动作 (JSON)">
            <Input.TextArea rows={3} placeholder='例：{"action": "推荐产品", "params": {"category": "高端理财"}}' style={{ fontFamily: 'monospace', fontSize: 12 }} />
          </Form.Item>
          <Row gutter={12}>
            <Col span={12}>
              <Form.Item name="confidence" label="置信度">
                <Input type="number" step="0.1" min="0" max="1" placeholder="0.0 ~ 1.0" />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="source" label="来源">
                <Select
                  options={[
                    { label: '人工', value: '人工' },
                    { label: '自动提取', value: '自动提取' },
                  ]}
                />
              </Form.Item>
            </Col>
          </Row>
        </Form>
      </Modal>

      {/* 编辑业务规则 Modal */}
      <Modal
        open={editRuleModalVisible}
        title="编辑业务规则"
        onCancel={() => { setEditRuleModalVisible(false); setSelectedRule(null); }}
        onOk={handleSaveEditRule}
        confirmLoading={ruleSaving}
        width={680}
        destroyOnHidden
      >
        <Form form={ruleForm} layout="vertical">
          <Form.Item name="name" label="规则名称" rules={[{ required: true, message: '请输入规则名称' }]}>
            <Input placeholder="例：高价值客户识别规则" />
          </Form.Item>
          <Row gutter={12}>
            <Col span={12}>
              <Form.Item name="type" label="规则类型" rules={[{ required: true }]}>
                <Select
                  options={[
                    { label: '条件规则', value: 'CONDITION' },
                    { label: '事件规则', value: 'EVENT' },
                    { label: '时序规则', value: 'TEMPORAL' },
                    { label: '组合规则', value: 'COMPOSITE' },
                    { label: 'SWRL 语义规则', value: 'SWRL' },
                  ]}
                />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="priority" label="优先级">
                <Select
                  options={[
                    { label: '严重', value: 'CRITICAL' },
                    { label: '高', value: 'HIGH' },
                    { label: '中', value: 'MEDIUM' },
                    { label: '低', value: 'LOW' },
                  ]}
                />
              </Form.Item>
            </Col>
          </Row>
          <Form.Item name="swrlRule" label="SWRL 规则表达式">
            <Input.TextArea
              rows={5}
              placeholder={'例：Person(?x) ^ hasAge(?x, ?age) ^ swrlb:greaterThan(?age, 18) -> Adult(?x)\n\n' +
                '语法：Body(?var1) ^ Body(?var2) ... -> Head(?var1)'}
              style={{ fontFamily: 'Consolas, Monaco, "Courier New", monospace', fontSize: 12 }}
            />
          </Form.Item>
          <Form.Item name="conditionJson" label="条件 (JSON)">
            <Input.TextArea rows={3} placeholder='例：{"field": "客户等级", "operator": "==", "value": "VIP"}' style={{ fontFamily: 'monospace', fontSize: 12 }} />
          </Form.Item>
          <Form.Item name="actionJson" label="动作 (JSON)">
            <Input.TextArea rows={3} placeholder='例：{"action": "推荐产品", "params": {"category": "高端理财"}}' style={{ fontFamily: 'monospace', fontSize: 12 }} />
          </Form.Item>
          <Row gutter={12}>
            <Col span={12}>
              <Form.Item name="confidence" label="置信度">
                <Input type="number" step="0.1" min="0" max="1" placeholder="0.0 ~ 1.0" />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="source" label="来源">
                <Select
                  options={[
                    { label: '人工', value: '人工' },
                    { label: '自动提取', value: '自动提取' },
                  ]}
                />
              </Form.Item>
            </Col>
          </Row>
        </Form>
      </Modal>

      {/* 拖拽创建关系 Modal */}
      <Modal
        title="创建关系"
        open={createEdgeModalVisible}
        onOk={handleCreateEdge}
        onCancel={() => {
          setCreateEdgeModalVisible(false);
          createEdgeForm.resetFields();
          setEdgeDraft(null);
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
              message={`从 ${protegeClasses.find((c: any) => c.iri === edgeDraft.sourceId)?.label || edgeDraft.sourceId} 到 ${protegeClasses.find((c: any) => c.iri === edgeDraft.targetId)?.label || edgeDraft.targetId}`}
              style={{ marginBottom: 16 }}
            />
          )}
        </Form>
      </Modal>

      {/* 双击编辑关系 Modal */}
      <Modal
        title="编辑关系"
        open={dblclickEditEdgeModalVisible}
        onOk={handleDblclickEditEdge}
        onCancel={() => setDblclickEditEdgeModalVisible(false)}
        confirmLoading={dblclickEditEdgeSubmitting}
        okText="保存"
        cancelText="取消"
      >
        <Form form={dblclickEditEdgeForm} layout="vertical" style={{ marginTop: 16 }}>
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
    </div>
  );
};

export default OntologyPage;
