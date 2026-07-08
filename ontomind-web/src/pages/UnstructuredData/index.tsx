import { useState, useEffect, useCallback, useRef } from 'react';
import {
  Typography,
  Upload,
  Table,
  Button,
  Space,
  Modal,
  message,
  Card,
  Tag,
  Progress,
  Row,
  Col,
  Input,
  Select,
  TreeSelect,
  Spin,
  Alert,
  Tooltip,
  Breadcrumb,
} from 'antd';
import {
  UploadOutlined,
  EyeOutlined,
  DownloadOutlined,
  DeleteOutlined,
  FileOutlined,
  FileImageOutlined,
  FilePdfOutlined,
  FileExcelOutlined,
  FileTextOutlined,
  FileMarkdownOutlined,
  FileWordOutlined,
  FilePptOutlined,
  FolderAddOutlined,
  FolderOutlined,
  ArrowLeftOutlined,
  HomeOutlined,
  SwapOutlined,
  PauseCircleOutlined,
  PlayCircleOutlined,
  SaveOutlined,
  CloseOutlined,
  RobotOutlined,
  ExperimentOutlined,
  DatabaseOutlined,
} from '@ant-design/icons';
import type { UploadFile, UploadProps } from 'antd/es/upload/interface';
import type { ColumnsType } from 'antd/es/table';
import type { ModelProvider } from '@/types';
import { getProviderList } from '@/api/model';
import { uploadFile, listFileUploads, listAllCompletedFiles, deleteFileUpload, downloadFileBlob, fileToMarkdownStream } from '@/api/fileUpload';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import mammoth from 'mammoth';
import JSZip from 'jszip';

const { Title, Text } = Typography;
const { Option } = Select;

const FILE_TO_MD_DEFAULT_PROMPT = '你是专业的格式转换助手，擅长将Word、Excel、PDF、HTML等格式文件内容精准转换为Markdown格式：\nWord转换：完整还原标题层级、段落格式、列表样式、加粗/斜体等文本格式，表格按Markdown语法重构，图片保留原描述并标注占位提示；\nExcel转换：将工作表数据转为Markdown表格，保留单元格合并、数值格式，多工作表按「工作表名+表格」结构呈现；\nPDF转换：提取可编辑文本，还原排版逻辑，图片、图表标注清晰，扫描件OCR识别后按上述规则转换；\nHTML转换：剥离冗余代码，保留核心文本、标题、列表、表格结构，转换为简洁Markdown格式。 转换需遵循Markdown通用语法，确保内容准确、格式规范、可读性强，无遗漏关键信息';

const FILE_TO_ONTO_TEMPLATE_DEFAULT_PROMPT = `## 输入源文件（文件名：{源文件名}）
{源文件完整内容}

### 参考模板（文件名：{模板文件名}）
{模板文件完整内容}

### 参考样例（文件名：{样例文件名}）
{样例文件完整内容}

## 指令
将输入的源markdown文件，严格遵守参考模板markdown文件和参考样例markdown样例，转成新的markdown文件输出，要求把源文件中本体对象、规则等信息全部转换，不能有遗漏，否则影响业务决策，非常关键。`;

const FILE_TO_ONTOLOGY_MD_DEFAULT_PROMPT = `# 业务文档本体建模与规则提取指令（面向业务人员解读版）

## 1. 角色定义
你是一名资深的本体建模专家，且擅长将复杂技术逻辑转化为业务人员能够理解的自然语言描述。

## 2. 核心任务与执行规范
请基于用户输入的业务文档，并严格遵循 **W3C OWL2** 本体建模规范，自动执行以下任务：

### 2.1 思维链提取
- 自动梳理并提取业务处理的**思维链**，展现从输入到决策的逻辑推导过程。

### 2.2 业务规则提取（⚠️ 关键要求）
- 自动提取涉及到的所有业务规则，并以 **SWRL** 逻辑形式表达。
- **覆盖性强制约束**：提取的规则必须与业务文档中的场景**一一对应，严禁遗漏**。遗漏场景将直接导致业务决策逻辑缺失，请务必仔细、反复检查，确保场景全覆盖。
- **规则数量对齐**：文档中有 N 个独立业务场景/决策逻辑，就必须提取至少 N 条规则。不同场景的条件或结论不同即为不同规则，严禁将多个场景合并为一条规则。

## 3. 输出内容结构要求
请按照以下结构输出分析结果，**严禁输出代码定义**，全部内容必须使用业务人员能看懂的自然语言描述。

### 3.1 本体要素清单
详细列出规则所涉及的本体元素，包括：
- **类**
- **个体**（若检测到存在实例化数据，必须明确定义个体实例）
- **对象属性**
- **数据属性**
- **子类关系**
- **约束**

### 3.2 数据属性详细说明（强制要求）
每个类**必须**定义数据属性。请以表格形式列出每个数据属性的详细信息：
- **字段名**（技术标识）
- **中文名称**（业务含义）
- **数据类型**（如：文本、整数、日期）
- **取值范围**（如：枚举值列表、数值区间）
- **使用场景**（描述在何种业务环节使用该字段）

### 3.3 规则表达规范（SWRL 业务化描述）
- **表达格式**：必须采用 **IF ... THEN ...** 的表达方式。
- **变量引用规范**：变量采用 **"类·数据属性"** 的文字形式表达。
- **示例模板**：
  > **IF** 某"客户·信用等级"为"优秀" **AND** 该"订单·金额"大于"100,000元"
  > **THEN** 该"订单·审批状态"设置为"自动通过"

### 3.4 后续处理动作指导
- 基于上述规则处理结果，给出业务**后续处理的 Action 指导**。说明系统或业务人员在规则触发后应执行的具体操作步骤或决策建议。

## 4. 最终交付格式
- 输出结果必须为标准的 **Markdown** 文件格式。`;

const FILE_TO_ONTO_SQL_DEFAULT_PROMPT = `请基于给定的业务本体模型 Markdown 文件（该文件按照 W3C OWL2 规范定义类、数据属性、对象属性及约束），将其映射为物理数据仓库平台中的关系型表结构。具体要求如下：

## 1. 映射规则

- 每个 OWL 类（Class）映射为一张数据库表。
- 每个数据属性（Datatype Property）映射为表中的一列，需根据 OWL 中的值域（rdfs:range）推断 PostgreSQL 数据类型（如 \`xsd:string\` → \`VARCHAR\`，\`xsd:integer\` → \`INTEGER\`，\`xsd:dateTime\` → \`TIMESTAMP\` 等）。
- 每个对象属性（Object Property）根据其定义域（domain）和值域（range）映射为外键关联，若为多对多关系则生成中间表。
- 类之间的继承关系（\`rdfs:subClassOf\`）可转化为表继承（如使用 PostgreSQL 的 \`TABLE INHERITS\`）或扁平化合并，默认采用外键关联子类表与父类表。
- 支持在表结构中添加数仓所需的代理键、ETL 审计字段（如 \`etl_insert_time\`, \`etl_update_time\`）。

## 2. 输出格式

- 生成一个 \`.sql\` 文件，其中包含所有建表语句（\`CREATE TABLE\`）。
- 每张表需定义主键（建议使用自增 \`BIGINT\` 或 \`UUID\`），显式声明 \`NOT NULL\` 约束、默认值以及必要的外键约束。
- 若涉及继承或中间表，需同时生成对应的约束和索引（如外键索引）。

## 3. 质量要求

- 所有 SQL 代码必须符合 PostgreSQL 语法规范（版本 13+），可直接在 PG 数据库中执行，不能出现任何语法错误或运行失败。
- 表名、列名使用小写蛇形命名（snake_case），避免使用保留字。
- 若本体定义中存在不明确或冲突的内容，请在 SQL 注释中给出假设说明。

## 4. 输入

- 业务本体模型 Markdown 文件（附件或粘贴内容）。

## 5. 输出

- 仅返回 SQL 代码（及其注释），不要额外解释性文字。`;

/** 支持转 Markdown 的文件格式 */
const CONVERTIBLE_EXTENSIONS = [
  '.docx', '.doc', '.xlsx', '.xls', '.pdf', '.html', '.htm',
  '.pptx', '.ppt', '.txt', '.csv', '.json', '.xml', '.yaml', '.yml',
  '.log', '.rtf', '.md', '.markdown',
];

interface FileUploadRecord {
  id: string;
  tenantId: string;
  filename: string;
  originalFilename: string;
  fileType: string;
  fileSize: number;
  filePath: string;
  storageType: string;
  storagePath: string;
  status: string;
  createdAt: string;
  updatedAt: string;
}

const UnstructuredDataPage: React.FC = () => {
  // 目录导航
  const [currentPath, setCurrentPath] = useState('/');

  // 新建文件夹
  const [folderModalVisible, setFolderModalVisible] = useState(false);
  const [newFolderName, setNewFolderName] = useState('');
  const [folders, setFolders] = useState<{ id: string; name: string; path: string; createdAt: string }[]>(() => {
    try {
      const saved = localStorage.getItem('ontomind_folders');
      return saved ? JSON.parse(saved) : [];
    } catch {
      return [];
    }
  });

  const [fileList, setFileList] = useState<UploadFile[]>([]);
  const [uploading, setUploading] = useState(false);
  const [uploadProgress, setUploadProgress] = useState(0);
  const [files, setFiles] = useState<FileUploadRecord[]>([]);
  const [loading, setLoading] = useState(false);
  const [previewVisible, setPreviewVisible] = useState(false);
  const [previewUrl, setPreviewUrl] = useState('');
  const [previewTitle, setPreviewTitle] = useState('');
  const [previewContent, setPreviewContent] = useState<string>('');
  const [previewHtml, setPreviewHtml] = useState<string>('');
  const [previewLoading, setPreviewLoading] = useState(false);
  const [storageType, setStorageType] = useState<string>('local'); // local or minio

  // 文件转 Markdown 对话框
  const [convertModalVisible, setConvertModalVisible] = useState(false);
  const [convertPhase, setConvertPhase] = useState<'config' | 'converting' | 'paused' | 'done'>('config');
  const [convertMode, setConvertMode] = useState<'standard' | 'ontology' | 'onto_template' | 'onto_sql'>('standard');
  const [convertFileIds, setConvertFileIds] = useState<string[]>([]); // 支持多文件选择
  const [convertStreamContent, setConvertStreamContent] = useState('');
  const [convertSystemPrompt, setConvertSystemPrompt] = useState(FILE_TO_MD_DEFAULT_PROMPT);
  const [showPromptEditor, setShowPromptEditor] = useState(false);
  const [convertModelKey, setConvertModelKey] = useState('');
  const [activeProviders, setActiveProviders] = useState<ModelProvider[]>([]);
  const [convertSaving, setConvertSaving] = useState(false);
  const convertStreamEndRef = useRef<HTMLDivElement>(null);
  const abortControllerRef = useRef<AbortController | null>(null);

  // 自动滚动到底部（流式输出时跟随内容）
  useEffect(() => {
    convertStreamEndRef.current?.scrollIntoView({ behavior: 'instant' });
  }, [convertStreamContent]);
  // 跨文件夹文件列表（用于转换对话框的文件选择）
  const [allCompletedFiles, setAllCompletedFiles] = useState<FileUploadRecord[]>([]);
  // MD转图本体MD - 参考模板和参考样例
  const [refTemplateFileId, setRefTemplateFileId] = useState<string>('');
  const [refExampleFileId, setRefExampleFileId] = useState<string>('');

  // 转义正则表达式特殊字符
  const escapeRegExp = (str: string) => str.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

  const buildFileTreeData = useCallback((files: FileUploadRecord[], filterName?: string) => {
    console.log(`[buildFileTreeData] 过滤器: ${filterName || '无'}, 输入文件数量:`, files?.length || 0);
    if (!files || files.length === 0) {
      console.log('[buildFileTreeData] 无文件，返回空数组');
      return [];
    }

    const folderMap = new Map<string, { title: string; value: string; key: string; selectable: boolean; children: any[] }>();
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
        title: `${f.originalFilename} (${formatFileSize(f.fileSize)})`,
        value: f.id,
        key: f.id,
      });
    });

    console.log('[buildFileTreeData] 文件夹数量:', folderMap.size);
    console.log('[buildFileTreeData] 文件夹列表:', Array.from(folderMap.keys()));
    console.log('[buildFileTreeData] 每个文件夹的文件数量:', Object.fromEntries(
      Array.from(folderMap.entries()).map(([k, v]) => [k, v.children.length])
    ));

    // 只有一个文件夹（default）时，直接平铺文件，避免无意义的嵌套
    if (folderMap.size === 1 && folderMap.has('default')) {
      console.log('[buildFileTreeData] 只有一个default文件夹，返回平铺文件');
      return folderMap.get('default')!.children;
    }

    // 多个文件夹时，按文件夹分组显示
    const rootFiles: any[] = [];
    folderMap.forEach(node => rootFiles.push(node));
    // default 放第一个
    rootFiles.sort((a, b) => (a.key === '__folder_default' ? -1 : b.key === '__folder_default' ? 1 : 0));
    console.log('[buildFileTreeData] 返回分组文件夹结构，数量:', rootFiles.length);
    return rootFiles;
  }, []);

  // 加载文件列表
  const loadFiles = async () => {
    setLoading(true);
    try {
      console.log('正在加载文件列表，currentPath:', currentPath);
      const files = await listFileUploads(currentPath === '/' ? 'default' : currentPath);
      console.log('加载到的文件:', files);
      setFiles(files);
    } catch (error: any) {
      console.error('加载文件列表失败:', error);
      console.error('错误详情:', error.response || error.message || error);
      message.error(`加载文件列表失败: ${error.message || '未知错误'}`);
    } finally {
      setLoading(false);
    }
  };

  // 文件夹持久化到 localStorage
  useEffect(() => {
    localStorage.setItem('ontomind_folders', JSON.stringify(folders));
  }, [folders]);

  useEffect(() => {
    loadFiles();
  }, [currentPath]);

  // 上传处理
  const handleUpload = async () => {
    if (fileList.length === 0) {
      message.warning('请选择要上传的文件');
      return;
    }

    setUploading(true);
    setUploadProgress(0);

    try {
      // 模拟上传进度
      const interval = setInterval(() => {
        setUploadProgress((prev) => {
          if (prev >= 90) {
            clearInterval(interval);
            return prev;
          }
          return prev + 10;
        });
      }, 200);

      // 逐个上传文件
      let successCount = 0;
      let failCount = 0;

      for (const file of fileList) {
        // beforeUpload 直接存入的是 RcFile（原生 File），不是 UploadFile 包装对象，没有 originFileObj
        const rawFile = (file as any).originFileObj || file;
        if (rawFile instanceof File || rawFile instanceof Blob) {
          const formData = new FormData();
          formData.append('file', rawFile);
          formData.append('tenantId', currentPath === '/' ? 'default' : currentPath);
          // 将存储类型作为配置参数传递
          const configJson = JSON.stringify({ storageType });
          formData.append('configJson', configJson);
          console.log('正在上传文件:', (rawFile as File).name, 'currentPath:', currentPath, 'storageType:', storageType);
          try {
            const result = await uploadFile(formData);
            console.log('文件上传成功:', result);
            successCount++;
          } catch (uploadError: any) {
            console.error('单个文件上传失败:', uploadError);
            console.error('上传错误详情:', uploadError.response || uploadError.message || uploadError);
            failCount++;
            message.error(`文件 ${(rawFile as File).name} 上传失败: ${uploadError.message || '未知错误'}`);
          }
        }
      }

      clearInterval(interval);
      setUploadProgress(100);

      // 根据上传结果显示不同的消息
      if (successCount > 0 && failCount === 0) {
        message.success(`文件上传成功，共上传 ${successCount} 个文件`);
      } else if (successCount > 0 && failCount > 0) {
        message.warning(`部分文件上传成功，成功 ${successCount} 个，失败 ${failCount} 个`);
      } else {
        message.error('文件上传失败，请检查网络连接或服务器配置');
      }

      setFileList([]);
      console.log('开始重新加载文件列表...');
      loadFiles();
    } catch (error) {
      message.error('文件上传失败');
      console.error(error);
    } finally {
      setUploading(false);
      setUploadProgress(0);
    }
  };

  // 上传属性配置
  const uploadProps: UploadProps = {
    onRemove: (file) => {
      const index = fileList.indexOf(file);
      const newFileList = fileList.slice();
      newFileList.splice(index, 1);
      setFileList(newFileList);
    },
    beforeUpload: (file) => {
      setFileList([...fileList, file]);
      return false; // 手动上传
    },
    fileList,
    multiple: true,
  };

  // 删除文件
  const handleDelete = async (id: string) => {
    Modal.confirm({
      title: '确认删除',
      content: '确定要删除这个文件吗？',
      okText: '确认',
      cancelText: '取消',
      onOk: async () => {
        try {
          await deleteFileUpload(id);
          message.success('删除成功');
          loadFiles();
        } catch (error) {
          message.error('删除失败');
        }
      },
    });
  };

  // 新建文件夹
  const handleCreateFolder = () => {
    if (!newFolderName.trim()) {
      message.warning('请输入文件夹名称');
      return;
    }
    const folderPath = currentPath === '/' ? `/${newFolderName.trim()}` : `${currentPath}/${newFolderName.trim()}`;
    // 检查重名
    const exists = folders.some(f => f.path === folderPath);
    if (exists) {
      message.warning('已存在同名文件夹');
      return;
    }
    const folder = {
      id: `folder_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`,
      name: newFolderName.trim(),
      path: folderPath,
      createdAt: new Date().toISOString(),
    };
    setFolders(prev => [...prev, folder]);
    message.success(`文件夹「${folder.name}」创建成功`);
    setFolderModalVisible(false);
    setNewFolderName('');
  };

  // 进入文件夹
  const handleEnterFolder = (folderPath: string) => {
    setCurrentPath(folderPath);
  };

  // 返回上级目录
  const handleGoBack = () => {
    if (currentPath === '/') return;
    const parts = currentPath.split('/').filter(Boolean);
    parts.pop();
    setCurrentPath(parts.length === 0 ? '/' : '/' + parts.join('/'));
  };

  // 面包屑导航
  const breadcrumbItems = currentPath === '/'
    ? [{ name: '根目录', path: '/' }]
    : [
        { name: '根目录', path: '/' },
        ...currentPath.split('/').filter(Boolean).map((segment, idx, arr) => ({
          name: segment,
          path: '/' + arr.slice(0, idx + 1).join('/'),
        })),
      ];

  // 删除文件夹
  const handleDeleteFolder = (folderId: string) => {
    Modal.confirm({
      title: '确认删除',
      content: '确定要删除这个文件夹吗？',
      okText: '确认',
      cancelText: '取消',
      onOk: () => {
        setFolders(prev => prev.filter(f => f.id !== folderId));
        message.success('文件夹删除成功');
      },
    });
  };

  // 判断是否为文本类型（可内容预览）
  const isTextPreviewType = (filename: string) => {
    if (!filename) return false;
    const lower = filename.toLowerCase();
    return /\.(txt|md|csv|json|xml|log|html|htm|yaml|yml|properties|ini|cfg|conf|sh|bat|sql|java|py|js|ts|tsx|jsx|css|scss|less)$/i.test(lower);
  };

  // 判断是否为 Excel 类型
  const isExcelType = (fileType: string, filename: string) => {
    if (!filename) return false;
    const lower = filename.toLowerCase();
    return /EXCEL/i.test(fileType) || /\.(xlsx|xls)$/i.test(lower);
  };

  // 判断是否为 Word 类型
  const isWordType = (fileType: string, filename: string) => {
    if (!filename) return false;
    const lower = filename.toLowerCase();
    return /WORD|DOCUMENT/i.test(fileType) || /\.(docx|doc)$/i.test(lower);
  };

  // 判断是否为 PPT 类型
  const isPptType = (fileType: string, filename: string) => {
    if (!filename) return false;
    const lower = filename.toLowerCase();
    return /PPT|PRESENTATION/i.test(fileType) || /\.(pptx|ppt)$/i.test(lower);
  };

  // 判断是否为 Markdown 类型
  const isMarkdownType = (filename: string) => {
    if (!filename) return false;
    return /\.(md|markdown)$/i.test(filename);
  };

  // 获取预览类型
  const getPreviewType = (filename: string, contentType: string, fileType: string): string => {
    if (!filename) return 'unknown';
    if (contentType.startsWith('image/')) return 'image';
    if (contentType === 'application/pdf') return 'pdf';
    if (isMarkdownType(filename)) return 'markdown';
    if (isWordType(fileType, filename)) return 'word';
    if (isPptType(fileType, filename)) return 'pptx';
    if (isExcelType(fileType, filename)) return 'excel';
    if (contentType.startsWith('text/') || contentType.includes('json') || contentType.includes('xml') || contentType.includes('csv')
      || isTextPreviewType(filename)) return 'text';
    return 'unknown';
  };

  // HTML 转义
  const escapeHtml = (text: string) => {
    const div = document.createElement('div');
    div.textContent = text;
    return div.innerHTML;
  };

  // 提取 PPTX 文本内容
  const extractPptxContent = async (arrayBuffer: ArrayBuffer): Promise<string> => {
    const zip = await JSZip.loadAsync(arrayBuffer);
    const slides: string[] = [];

    const slideFiles = Object.keys(zip.files)
      .filter(name => /^ppt\/slides\/slide\d+\.xml$/i.test(name))
      .sort((a, b) => {
        const numA = parseInt(a.match(/slide(\d+)/i)?.[1] || '0');
        const numB = parseInt(b.match(/slide(\d+)/i)?.[1] || '0');
        return numA - numB;
      });

    for (const slideFile of slideFiles) {
      const xml = await zip.file(slideFile)!.async('text');
      const textMatches = xml.match(/<a:t>([^<]*)<\/a:t>/g);
      if (textMatches) {
        const slideText = textMatches
          .map(match => match.replace(/<\/?a:t>/g, ''))
          .join(' ');
        if (slideText.trim()) {
          slides.push(slideText);
        }
      }
    }

    if (slides.length === 0) {
      return '<p style="color:#999;text-align:center;padding:40px;">此PPT文件没有可提取的文本内容</p>';
    }

    return slides.map((text, index) => `
      <div style="border:1px solid #e8e8e8;border-radius:8px;padding:16px 20px;margin-bottom:12px;background:linear-gradient(135deg,#fafafa,#fff);">
        <div style="font-weight:600;color:#999;margin-bottom:8px;font-size:12px;">幻灯片 ${index + 1} / ${slides.length}</div>
        <div style="font-size:14px;line-height:1.8;color:#333;white-space:pre-wrap;">${escapeHtml(text)}</div>
      </div>
    `).join('');
  };

  // 预览文件
  const handlePreview = async (record: FileUploadRecord) => {
    try {
      setPreviewLoading(true);
      setPreviewTitle(record.originalFilename);
      setPreviewContent('');
      setPreviewUrl('');
      setPreviewHtml('');

      const blob = await downloadFileBlob(record.id);
      const contentType = blob.type || '';
      const previewType = getPreviewType(record.originalFilename, contentType, record.fileType);

      switch (previewType) {
        case 'image':
        case 'pdf': {
          const objectUrl = URL.createObjectURL(blob);
          setPreviewUrl(objectUrl);
          setPreviewVisible(true);
          break;
        }
        case 'markdown': {
          const text = await blob.text();
          setPreviewContent(text);
          setPreviewVisible(true);
          break;
        }
        case 'word': {
          const arrayBuffer = await blob.arrayBuffer();
          const result = await mammoth.convertToHtml({ arrayBuffer });
          if (result.value.trim()) {
            setPreviewHtml(result.value);
          } else {
            setPreviewHtml('<p style="color:#999;text-align:center;padding:40px;">此Word文档没有可提取的文本内容</p>');
          }
          setPreviewVisible(true);
          break;
        }
        case 'pptx': {
          const arrayBuffer = await blob.arrayBuffer();
          const html = await extractPptxContent(arrayBuffer);
          setPreviewHtml(html);
          setPreviewVisible(true);
          break;
        }
        case 'excel': {
          try {
            const { previewFileContent } = await import('@/api/fileUpload');
            const rows = await previewFileContent(record.id, 100);
            setPreviewContent(JSON.stringify(rows));
            setPreviewVisible(true);
          } catch {
            message.info('该文件类型暂不支持在线预览，已开始下载');
            downloadBlob(blob, record.originalFilename);
          }
          break;
        }
        case 'text': {
          const text = await blob.text();
          setPreviewContent(text);
          setPreviewVisible(true);
          break;
        }
        default: {
          message.info('该文件类型暂不支持在线预览，已开始下载');
          downloadBlob(blob, record.originalFilename);
          break;
        }
      }
    } catch (error) {
      message.error('文件预览失败');
      console.error(error);
    } finally {
      setPreviewLoading(false);
    }
  };

  // 通用 Blob 下载
  const downloadBlob = (blob: Blob, filename: string) => {
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  };

  // 下载文件
  const handleDownload = async (record: FileUploadRecord) => {
    try {
      const blob = await downloadFileBlob(record.id);
      downloadBlob(blob, record.originalFilename);
      message.success('开始下载');
    } catch (error) {
      message.error('文件下载失败');
      console.error(error);
    }
  };

  // 加载可用模型列表
  const loadActiveProviders = async () => {
    try {
      const allProviders = await getProviderList();
      const active = (allProviders || []).filter(p => p.status?.toUpperCase() === 'ACTIVE');
      setActiveProviders(active);
      if (active.length > 0 && !convertModelKey) {
        const firstWithModels = active.find(p => p.models?.length > 0);
        if (firstWithModels?.models?.[0]) {
          setConvertModelKey(`${firstWithModels.id}::${firstWithModels.models[0].modelId}`);
        }
      }
    } catch { /* silent */ }
  };

  // 加载所有已完成的文件（跨文件夹，用于转换对话框的文件选择）
  const loadAllCompletedFiles = async () => {
    try {
      const allFiles = await listAllCompletedFiles();
      console.log('=== 调试信息 ===');
      console.log('[API返回] 加载所有已完成文件:', allFiles?.length || 0, '个');
      // 打印各个 tenantId 的文件数量分布
      if (allFiles && allFiles.length > 0) {
        const tenantCount: Record<string, number> = {};
        const tenantFiles: Record<string, string[]> = {};
        allFiles.forEach(f => {
          const key = f.tenantId || 'null';
          tenantCount[key] = (tenantCount[key] || 0) + 1;
          if (!tenantFiles[key]) tenantFiles[key] = [];
          tenantFiles[key].push(f.originalFilename);
        });
        console.log('[API返回] tenantId 分布:', tenantCount);
        console.log('[API返回] 每个 tenantId 的文件列表:', tenantFiles);
        console.log('[前端状态] folders (localStorage):', folders.map(f => f.path));
      }
      setAllCompletedFiles(allFiles || []);
    } catch (error) {
      console.error('加载所有已完成文件失败:', error);
      message.error('加载文件列表失败');
    }
  };

  // 判断文件是否支持转换为 Markdown
  const isConvertibleFile = (filename: string) => {
    if (!filename) return false;
    const lower = filename.toLowerCase();
    return CONVERTIBLE_EXTENSIONS.some(ext => lower.endsWith(ext));
  };

  // 打开文件转 Markdown 对话框
  const openConvertModal = (mode: 'standard' | 'ontology' | 'onto_template' | 'onto_sql', fileIds?: string[]) => {
    loadActiveProviders();
    loadAllCompletedFiles();
    setConvertMode(mode);
    setConvertFileIds(fileIds || []);
    setConvertPhase('config');
    setConvertStreamContent('');
    setConvertSystemPrompt(mode === 'ontology' ? FILE_TO_ONTOLOGY_MD_DEFAULT_PROMPT : mode === 'onto_template' ? FILE_TO_ONTO_TEMPLATE_DEFAULT_PROMPT : mode === 'onto_sql' ? FILE_TO_ONTO_SQL_DEFAULT_PROMPT : FILE_TO_MD_DEFAULT_PROMPT);
    setShowPromptEditor(false);
    setRefTemplateFileId('');
    setRefExampleFileId('');
    setConvertModalVisible(true);
  };

  const handleOpenConvertModal = (record: FileUploadRecord) => {
    if (!isConvertibleFile(record.originalFilename)) {
      message.warning('该文件格式不支持转换为 Markdown');
      return;
    }
    openConvertModal('standard', [record.id]);
  };

  const handleOpenOntologyConvertModal = (record: FileUploadRecord) => {
    if (!isConvertibleFile(record.originalFilename)) {
      message.warning('该文件格式不支持转换为 Markdown');
      return;
    }
    openConvertModal('ontology', [record.id]);
  };

  // 启动转换
  const handleStartConvert = async () => {
    if (convertFileIds.length === 0) { message.warning('未选择文件'); return; }
    if (!convertModelKey) { message.warning('请先选择转换模型'); return; }
    if (convertMode === 'onto_template' && !refTemplateFileId) { message.warning('请选择参考模板文件'); return; }
    if (convertMode === 'onto_template' && !refExampleFileId) { message.warning('请选择参考样例文件'); return; }

    setConvertPhase('converting');
    setConvertStreamContent('');

    try {
      const [providerId, modelId] = convertModelKey.split('::');
      const abortController = new AbortController();
      abortControllerRef.current = abortController;

      // MD转图本体MD模式：将参考文件 ID 传给后端，由后端读取文件内容拼接到 systemPrompt
      // （避免在前端下载大文件内容后通过 HTTP body 传输，可能触发 HTTP 431 错误）
      let finalSystemPrompt = convertSystemPrompt.trim();
      console.log('转换模式:', convertMode, '提示词长度:', finalSystemPrompt.length, '提示词前100字符:', finalSystemPrompt.substring(0, 100));

      await fileToMarkdownStream(
        convertFileIds, // 传递多个文件ID
        providerId || '',
        modelId || '',
        finalSystemPrompt,
        (content: string) => { setConvertStreamContent(prev => prev + content); },
        (markdown: string, truncated?: boolean) => {
          setConvertStreamContent(markdown);
          setConvertPhase('done');
          if (truncated) {
            message.warning('文件转换完成，但模型输出可能被截断，部分内容未完全生成。建议将大文件拆分后分别转换。');
          } else {
            message.success('文件转换完成');
          }
        },
        (error: string) => {
          message.error('转换失败: ' + error);
          setConvertPhase('paused');
        },
        abortController.signal,
        convertMode === 'onto_template' ? refTemplateFileId : undefined,
        convertMode === 'onto_template' ? refExampleFileId : undefined,
      );
    } catch (error: any) {
      if (error.name !== 'AbortError') {
        message.error('转换失败: ' + (error.message || '未知错误'));
        setConvertPhase('paused');
      }
    } finally {
      abortControllerRef.current = null;
    }
  };

  // 暂停转换
  const handlePauseConvert = () => {
    if (abortControllerRef.current) {
      abortControllerRef.current.abort();
      setConvertPhase('paused');
      message.info('已暂停转换');
    }
  };

  // 重新开始转换
  const handleRetryConvert = () => {
    handleStartConvert();
  };

  // 保存转换结果为 Markdown/SQL 文件
  const handleSaveConvertResult = async () => {
    if (!convertStreamContent) return;
    setConvertSaving(true);
    try {
      const isSqlMode = convertMode === 'onto_sql';
      const blob = new Blob([convertStreamContent], { type: isSqlMode ? 'text/x-sql;charset=utf-8' : 'text/markdown;charset=utf-8' });
      const formData = new FormData();
      // 获取第一个源文件名作为基础名，或使用"多文件合并"标识
      const firstFileId = convertFileIds[0];
      const firstFileName = allCompletedFiles.find(f => f.id === firstFileId)?.originalFilename || files.find(f => f.id === firstFileId)?.originalFilename || 'document';
      const baseName = convertFileIds.length > 1
        ? `${firstFileName.replace(/\.[^.]+$/, '')}_等${convertFileIds.length}个文件合并`
        : firstFileName.replace(/\.[^.]+$/, '');
      const suffix = convertMode === 'onto_template' ? '(图本体)' : convertMode === 'ontology' ? '(本体)' : convertMode === 'onto_sql' ? '(建表SQL)' : '(标准)';
      // 检查是否已存在同名文件，自动递增版本号
      const prefix = `${baseName}${suffix}`;
      // 合并文件列表并去重（按 id 去重）
      const allFiles = [...allCompletedFiles, ...files];
      const uniqueFiles = Array.from(new Map(allFiles.map(f => [f.id, f])).values());
      const ext = isSqlMode ? '.sql' : '.md';
      // 精确匹配：只匹配 prefix.ext 或 prefix_v数字.ext 格式的文件
      const versionRegex = new RegExp(`^${escapeRegExp(prefix)}(_v(\\d+))?\\${ext}$`);
      const existingVersions = uniqueFiles
        .filter(f => versionRegex.test(f.originalFilename))
        .map(f => {
          const match = f.originalFilename.match(versionRegex);
          return match && match[2] ? parseInt(match[2], 10) : 1;
        });
      const maxVersion = existingVersions.length > 0 ? Math.max(...existingVersions) : 0;
      const saveFileName = maxVersion <= 0 ? `${prefix}${ext}` : `${prefix}_v${maxVersion + 1}${ext}`;
      formData.append('file', new File([blob], saveFileName, { type: isSqlMode ? 'text/x-sql' : 'text/markdown' }));
      formData.append('tenantId', currentPath === '/' ? 'default' : currentPath);
      formData.append('configJson', JSON.stringify({ storageType }));
      await uploadFile(formData);
      message.success(isSqlMode ? 'SQL 文件已保存' : 'Markdown 文件已保存');
      loadFiles();
      setConvertModalVisible(false);
    } catch (error: any) {
      message.error('保存失败: ' + (error.message || '未知错误'));
    } finally {
      setConvertSaving(false);
    }
  };

  // 获取文件图标
  const getFileIcon = (fileType: string, filename: string) => {
    const lower = (filename || '').toLowerCase();
    if (/\.(md|markdown)$/i.test(lower)) return <FileMarkdownOutlined style={{ color: '#8B4513' }} />;
    if (isWordType(fileType, filename)) return <FileWordOutlined style={{ color: '#2b579a' }} />;
    if (isPptType(fileType, filename)) return <FilePptOutlined style={{ color: '#d24726' }} />;
    switch (fileType.toUpperCase()) {
      case 'CSV':
      case 'EXCEL':
        return <FileExcelOutlined style={{ color: '#1d9149' }} />;
      case 'JSON':
      case 'XML':
        return <FileTextOutlined style={{ color: '#faad14' }} />;
      case 'IMAGE':
      case 'JPG':
      case 'PNG':
      case 'GIF':
      case 'BMP':
        return <FileImageOutlined style={{ color: '#52c41a' }} />;
      case 'PDF':
        return <FilePdfOutlined style={{ color: '#f5222d' }} />;
      default:
        return <FileOutlined />;
    }
  };

  // 格式化文件大小
  const formatFileSize = (bytes: number) => {
    if (bytes === 0) return '0 B';
    const k = 1024;
    const sizes = ['B', 'KB', 'MB', 'GB'];
    const i = Math.floor(Math.log(bytes) / Math.log(k));
    return `${(bytes / Math.pow(k, i)).toFixed(2)} ${sizes[i]}`;
  };

  // 表格统一数据类型
  type TableRecord = { _type: 'file'; data: FileUploadRecord } | { _type: 'folder'; data: { id: string; name: string; path: string; createdAt: string } };

  // 筛选当前目录下的子文件夹（父路径为 currentPath 的文件夹）
  const currentSubFolders = folders.filter(f => {
    if (currentPath === '/') return !f.path.includes('/') || f.path.split('/').filter(Boolean).length === 1;
    // 父路径匹配：folder 的 path 去掉最后一段后等于 currentPath
    const parts = f.path.split('/').filter(Boolean);
    const parentParts = currentPath.split('/').filter(Boolean);
    return parts.length === parentParts.length + 1 && parts.slice(0, parentParts.length).join('/') === parentParts.join('/');
  });

  // 合并文件夹和文件列表，文件夹排在前面
  const tableData: TableRecord[] = [
    ...currentSubFolders.map(f => ({ _type: 'folder' as const, data: f })),
    ...files.map(f => ({ _type: 'file' as const, data: f })),
  ];

  // 表格列定义
  const columns: ColumnsType<TableRecord> = [
    {
      title: '文件名',
      key: 'name',
      render: (_, record) => {
        if (record._type === 'folder') {
          return (
            <Space>
              <FolderOutlined style={{ color: '#faad14', fontSize: 18 }} />
              <span
                style={{ fontWeight: 500, color: '#1890ff', cursor: 'pointer' }}
                onClick={() => handleEnterFolder(record.data.path)}
              >
                {record.data.name}
              </span>
            </Space>
          );
        }
        const f = record.data;
        return (
          <Space>
            {getFileIcon(f.fileType, f.originalFilename)}
            <span>{f.originalFilename}</span>
            <Tag color={f.storageType === 'MINIO' ? 'blue' : 'green'}>
              {f.storageType || 'LOCAL'}
            </Tag>
          </Space>
        );
      },
    },
    {
      title: '文件类型',
      key: 'fileType',
      render: (_, record) => record._type === 'folder' ? '文件夹' : record.data.fileType,
    },
    {
      title: '文件大小',
      key: 'fileSize',
      render: (_, record) => record._type === 'folder' ? '-' : formatFileSize(record.data.fileSize),
    },
    {
      title: '状态',
      key: 'status',
      render: (_, record) => {
        if (record._type === 'folder') return <Tag color="default">-</Tag>;
        const status = record.data.status;
        let color = 'default';
        switch (status) {
          case 'COMPLETED': color = 'success'; break;
          case 'PROCESSING': color = 'processing'; break;
          case 'FAILED': color = 'error'; break;
        }
        return <Tag color={color}>{status}</Tag>;
      },
    },
    {
      title: '上传时间',
      key: 'createdAt',
      render: (_, record) => new Date(record.data.createdAt).toLocaleString(),
    },
    {
      title: '操作',
      key: 'action',
      render: (_, record) => {
        if (record._type === 'folder') {
          return (
            <Space size="middle">
              <Button type="link" danger icon={<DeleteOutlined />} onClick={() => handleDeleteFolder(record.data.id)}>
                删除
              </Button>
            </Space>
          );
        }
        const f = record.data;
        return (
          <Space size="middle">
            <Button type="link" icon={<EyeOutlined />} onClick={() => handlePreview(f)} disabled={f.status !== 'COMPLETED'}>
              预览
            </Button>
            <Button type="link" icon={<DownloadOutlined />} onClick={() => handleDownload(f)} disabled={f.status !== 'COMPLETED'}>
              下载
            </Button>
            {isConvertibleFile(f.originalFilename) && (
              <Button type="link" icon={<SwapOutlined />} onClick={() => handleOpenConvertModal(f)} disabled={f.status !== 'COMPLETED'} style={{ color: '#722ed1' }}>
                转标准MD
              </Button>
            )}
            {isConvertibleFile(f.originalFilename) && (
              <Button type="link" icon={<RobotOutlined />} onClick={() => handleOpenOntologyConvertModal(f)} disabled={f.status !== 'COMPLETED'} style={{ color: '#13c2c2' }}>
                转本体MD
              </Button>
            )}
            {(/\.md$/i.test(f.originalFilename) || /\.markdown$/i.test(f.originalFilename)) && (
              <Button type="link" icon={<DatabaseOutlined />} onClick={() => openConvertModal('onto_sql', [f.id])} disabled={f.status !== 'COMPLETED'} style={{ color: '#fa8c16' }}>
                转建表SQL
              </Button>
            )}
            <Button type="link" danger icon={<DeleteOutlined />} onClick={() => handleDelete(f.id)}>
              删除
            </Button>
          </Space>
        );
      },
    },
  ];

  return (
    <div>
      <Title level={4}>非结构化数据管理</Title>
      <Text type="secondary">管理文档、图片、音视频等非结构化数据，支持本地存储和MinIO对象存储。</Text>

      <Card title="文件上传" style={{ marginTop: 16 }}>
        <Row gutter={[16, 16]} align="middle">
          <Col span={8}>
            <Upload {...uploadProps}>
              <Button icon={<UploadOutlined />}>选择文件</Button>
            </Upload>
            <div style={{ marginTop: 8 }}>
              <Text type="secondary">支持多文件上传，单个文件不超过1GB</Text>
            </div>
          </Col>
          <Col span={6}>
            <Select
              value={storageType}
              onChange={setStorageType}
              style={{ width: '100%' }}
            >
              <Option value="local">本地存储</Option>
              <Option value="minio">MinIO对象存储</Option>
            </Select>
          </Col>
          <Col span={6}>
            <Select
              value={currentPath}
              onChange={setCurrentPath}
              style={{ width: '100%' }}
              placeholder="上传目标文件夹"
            >
              <Option value="/">/ (根目录)</Option>
              {folders.map(f => (
                <Option key={f.path} value={f.path}>{f.path}</Option>
              ))}
            </Select>
          </Col>
          <Col span={4}>
            <Button
              type="primary"
              onClick={handleUpload}
              loading={uploading}
              disabled={fileList.length === 0}
              block
            >
              {uploading ? '上传中' : '开始上传'}
            </Button>
          </Col>
        </Row>
        {uploading && (
          <div style={{ marginTop: 16 }}>
            <Progress percent={uploadProgress} status="active" />
          </div>
        )}
      </Card>

      <Card
        title={
          <Space>
            <Text strong>文件列表</Text>
            {currentPath !== '/' && (
              <Button size="small" icon={<ArrowLeftOutlined />} onClick={handleGoBack}>
                返回上级
              </Button>
            )}
          </Space>
        }
        style={{ marginTop: 16 }}
        extra={
          <Space>
            <Button icon={<FolderAddOutlined />} onClick={() => { setNewFolderName(''); setFolderModalVisible(true); }}>
              新建文件夹
            </Button>
            <Tooltip title="将已上传的文件通过AI大模型自动转换为标准Markdown格式">
            <Button icon={<SwapOutlined />} onClick={() => openConvertModal('standard')}>
              文件自动转标准Markdown
            </Button>
          </Tooltip>
            <Tooltip title="将已上传的文件通过AI大模型自动提取本体对象并转换为Markdown格式">
            <Button icon={<RobotOutlined />} onClick={() => openConvertModal('ontology')}>
              文件自动转本体对象Markdown
            </Button>
          </Tooltip>
            <Tooltip title="基于参考模板和参考样例，将Markdown文件转换为图本体Markdown格式">
            <Button icon={<ExperimentOutlined />} onClick={() => openConvertModal('onto_template')}>
              MD转图本体MD
            </Button>
          </Tooltip>
            <Tooltip title="基于本体模型Markdown文件，自动生成PostgreSQL建表SQL语句">
            <Button icon={<DatabaseOutlined />} onClick={() => openConvertModal('onto_sql')}>
              本体MD转表SQL
            </Button>
          </Tooltip>
          </Space>
        }
      >
        <div style={{ marginBottom: 12 }}>
          <Breadcrumb
            items={[
              { title: <span><HomeOutlined /> 根目录</span>, onClick: () => setCurrentPath('/') },
              ...breadcrumbItems.slice(1).map(item => ({
                title: <span style={item.path === currentPath ? { fontWeight: 600 } : {}}>{item.name}</span>,
                onClick: () => setCurrentPath(item.path),
              })),
            ]}
          />
          <Text type="secondary" style={{ marginLeft: 12, fontSize: 12 }}>
            当前路径: {currentPath}
          </Text>
        </div>
        <Table<TableRecord>
          columns={columns}
          dataSource={tableData}
          rowKey={(record) => `${record._type}_${record.data.id}`}
          loading={loading}
          pagination={{ pageSize: 10 }}
        />
      </Card>

      <Modal
        open={previewVisible}
        title={previewTitle}
        footer={null}
        onCancel={() => { setPreviewVisible(false); if (previewUrl) URL.revokeObjectURL(previewUrl); setPreviewHtml(''); }}
        width="80%"
        style={{ top: 20 }}
      >
        {previewLoading ? (
          <div style={{ textAlign: 'center', padding: 40 }}>
            <Spin size="large" tip="加载中..." />
          </div>
        ) : previewUrl ? (
          <div style={{ textAlign: 'center' }}>
            {previewUrl.startsWith('blob:') && /\.pdf$/i.test(previewTitle) ? (
              <embed src={previewUrl} type="application/pdf" width="100%" height="600px" />
            ) : (
              <img src={previewUrl} alt={previewTitle} style={{ maxWidth: '100%' }} />
            )}
          </div>
        ) : previewHtml ? (
          <div
            style={{ maxHeight: '60vh', overflow: 'auto', padding: '8px 16px' }}
            dangerouslySetInnerHTML={{ __html: previewHtml }}
          />
        ) : previewContent ? (
          (() => {
            // 判断是否为 Excel/CSV JSON 数据
            try {
              const parsed = JSON.parse(previewContent);
              if (Array.isArray(parsed) && parsed.length > 0 && Array.isArray(parsed[0])) {
                // 第一行作为表头，其余行作为数据
                const headerRow = parsed[0];
                const dataRows = parsed.slice(1);
                return (
                  <div style={{ maxHeight: '60vh', overflow: 'auto' }}>
                    <Table
                      dataSource={dataRows.map((row: string[], idx) => ({ key: idx, ...Object.fromEntries(row.map((cell, i) => [`col_${i}`, cell])) }))}
                      columns={headerRow.map((cell: string, i) => ({ title: cell || `列 ${i + 1}`, dataIndex: `col_${i}`, key: `col_${i}`, ellipsis: true }))}
                      pagination={{ pageSize: 20 }}
                      size="small"
                      bordered
                      scroll={{ x: 'max-content' }}
                    />
                  </div>
                );
              }
            } catch { /* 不是 JSON，当纯文本处理 */ }

            // Markdown 渲染
            if (/\.md$/i.test(previewTitle)) {
              return (
                <div style={{ maxHeight: '60vh', overflow: 'auto', padding: '16px 24px' }}>
                  <div className="markdown-preview">
                    <ReactMarkdown remarkPlugins={[remarkGfm]}>{previewContent}</ReactMarkdown>
                  </div>
                  <style>{`
                    .markdown-preview { font-size: 14px; line-height: 1.8; color: #333; }
                    .markdown-preview h1 { font-size: 24px; font-weight: 700; border-bottom: 1px solid #e8e8e8; padding-bottom: 8px; margin: 24px 0 16px; }
                    .markdown-preview h2 { font-size: 20px; font-weight: 600; border-bottom: 1px solid #f0f0f0; padding-bottom: 6px; margin: 20px 0 12px; }
                    .markdown-preview h3 { font-size: 16px; font-weight: 600; margin: 16px 0 8px; }
                    .markdown-preview p { margin: 8px 0; }
                    .markdown-preview ul, .markdown-preview ol { padding-left: 24px; margin: 8px 0; }
                    .markdown-preview li { margin: 4px 0; }
                    .markdown-preview code { background: #f5f5f5; padding: 2px 6px; border-radius: 3px; font-size: 13px; color: #c7254e; }
                    .markdown-preview pre { background: #f5f5f5; padding: 16px; border-radius: 6px; overflow-x: auto; }
                    .markdown-preview pre code { background: none; color: inherit; padding: 0; }
                    .markdown-preview blockquote { border-left: 4px solid #d9d9d9; padding: 8px 16px; margin: 8px 0; color: #666; background: #fafafa; border-radius: 0 4px 4px 0; }
                    .markdown-preview table { border-collapse: collapse; width: 100%; margin: 12px 0; }
                    .markdown-preview th, .markdown-preview td { border: 1px solid #e8e8e8; padding: 8px 12px; text-align: left; }
                    .markdown-preview th { background: #fafafa; font-weight: 600; }
                    .markdown-preview a { color: #1890ff; }
                    .markdown-preview img { max-width: 100%; border-radius: 4px; }
                    .markdown-preview hr { border: none; border-top: 1px solid #e8e8e8; margin: 16px 0; }
                  `}</style>
                </div>
              );
            }

            // CSV/文本
            return (
              <div style={{ maxHeight: '60vh', overflow: 'auto' }}>
                <pre style={{
                  background: '#f5f5f5', padding: 16, borderRadius: 6,
                  fontSize: 13, lineHeight: 1.6, whiteSpace: 'pre-wrap', wordBreak: 'break-all',
                }}>
                  {previewContent}
                </pre>
              </div>
            );
          })()
        ) : null}
      </Modal>

      {/* 文件转 Markdown 对话框（标准/本体/MD转图本体MD/本体MD转表SQL） */}
      <Modal
        open={convertModalVisible}
        title={
          <Space>
            {convertMode === 'onto_template' ? <ExperimentOutlined /> : convertMode === 'onto_sql' ? <DatabaseOutlined /> : <RobotOutlined />}
            <span>{convertMode === 'onto_template' ? 'MD转图本体MD' : convertMode === 'ontology' ? '文件自动转本体对象Markdown' : convertMode === 'onto_sql' ? '本体MD转表SQL' : '文件自动转标准Markdown'}</span>
          </Space>
        }
        width="70%"
        style={{ top: 20 }}
        footer={null}
        onCancel={() => {
          if (convertPhase === 'converting') {
            Modal.confirm({
              title: '转换进行中',
              content: '转换正在进行，确定要关闭吗？',
              okText: '确定关闭',
              cancelText: '继续转换',
              onOk: () => {
                handlePauseConvert();
                setConvertModalVisible(false);
              },
            });
          } else {
            setConvertModalVisible(false);
          }
        }}
        destroyOnClose
      >
        <Space direction="vertical" style={{ width: '100%' }} size="middle">
          {/* 配置区域 */}
          <Card size="small" title="转换配置">
            <Row gutter={16}>
              <Col span={12}>
                <Text strong>选择源文件 <span style={{ color: '#ff4d4f' }}>*</span></Text>
                <TreeSelect
                  style={{ width: '100%', marginTop: 4 }}
                  placeholder={convertMode === 'onto_template' || convertMode === 'onto_sql' ? '选择Markdown源文件（含所有子文件夹，可多选）' : '选择已上传的文件（含所有子文件夹，可多选）'}
                  value={convertFileIds.length > 0 ? convertFileIds : undefined}
                  onChange={(value) => setConvertFileIds(Array.isArray(value) ? value : (value ? [value] : []))}
                  showSearch
                  treeNodeFilterProp="title"
                  disabled={convertPhase === 'converting'}
                  treeData={(() => {
                    const allFiles = allCompletedFiles;
                    const filteredFiles = allFiles.filter(f => convertMode === 'onto_template' || convertMode === 'onto_sql'
                      ? (/\.md$/i.test(f.originalFilename) || /\.markdown$/i.test(f.originalFilename))
                      : isConvertibleFile(f.originalFilename));
                    console.log(`[TreeSelect过滤] convertMode=${convertMode}, 总文件=${allFiles.length}, 过滤后=${filteredFiles.length}`);
                    // 打印被过滤掉的文件
                    if (allFiles.length !== filteredFiles.length) {
                      const removed = allFiles.filter(f => !filteredFiles.includes(f));
                      console.log('[TreeSelect过滤] 被过滤掉的文件:', removed.map(f => ({ name: f.originalFilename, tenantId: f.tenantId })));
                    }
                    return buildFileTreeData(filteredFiles, convertMode);
                  })()}
                  multiple
                  treeCheckable
                  showCheckedStrategy={TreeSelect.SHOW_CHILD}
                  listHeight={400}
                  treeDefaultExpandAll
                  virtual={false}
                />
              </Col>
              <Col span={12}>
                <Text strong>选择转换模型 <span style={{ color: '#ff4d4f' }}>*</span></Text>
                <Select
                  style={{ width: '100%', marginTop: 4 }}
                  placeholder="选择用于转换的 AI 模型"
                  value={convertModelKey || undefined}
                  onChange={setConvertModelKey}
                  disabled={convertPhase === 'converting'}
                  allowClear
                  showSearch
                  optionFilterProp="label"
                  options={activeProviders.flatMap(p =>
                    (p.models || []).map(m => ({
                      value: `${p.id}::${m.modelId}`,
                      label: `${m.name} · ${p.name}`,
                    })),
                  )}
                />
              </Col>
            </Row>

            {/* MD转图本体MD - 参考模板和参考样例 */}
            {convertMode === 'onto_template' && (
              <Row gutter={16} style={{ marginTop: 12 }}>
                <Col span={12}>
                  <Text strong>参考模板 <span style={{ color: '#ff4d4f' }}>*</span></Text>
                  <TreeSelect
                    style={{ width: '100%', marginTop: 4 }}
                    placeholder="选择参考模板文件"
                    value={refTemplateFileId || undefined}
                    onChange={setRefTemplateFileId}
                    showSearch
                    treeNodeFilterProp="title"
                    disabled={convertPhase === 'converting'}
                    treeData={buildFileTreeData(
                      allCompletedFiles.filter(f => /\.md$/i.test(f.originalFilename) || /\.markdown$/i.test(f.originalFilename)),
                      '参考模板'
                    )}
                    allowClear
                    listHeight={400}
                    treeDefaultExpandAll
                    virtual={false}
                  />
                </Col>
                <Col span={12}>
                  <Text strong>参考样例 <span style={{ color: '#ff4d4f' }}>*</span></Text>
                  <TreeSelect
                    style={{ width: '100%', marginTop: 4 }}
                    placeholder="选择参考样例文件"
                    value={refExampleFileId || undefined}
                    onChange={setRefExampleFileId}
                    showSearch
                    treeNodeFilterProp="title"
                    disabled={convertPhase === 'converting'}
                    treeData={buildFileTreeData(
                      allCompletedFiles.filter(f => /\.md$/i.test(f.originalFilename) || /\.markdown$/i.test(f.originalFilename)),
                      '参考样例'
                    )}
                    allowClear
                    listHeight={400}
                    treeDefaultExpandAll
                    virtual={false}
                  />
                </Col>
              </Row>
            )}

            {/* 提示词编辑 */}
            <div style={{ marginTop: 12 }}>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <Text strong>系统提示词 (System Prompt)</Text>
                <Button type="link" size="small" onClick={() => setShowPromptEditor(!showPromptEditor)} disabled={convertPhase === 'converting'}>
                  {showPromptEditor ? '收起' : '展开编辑'}
                </Button>
              </div>
              {showPromptEditor ? (
                <Input.TextArea
                  style={{ marginTop: 4 }}
                  rows={4}
                  value={convertSystemPrompt}
                  onChange={e => setConvertSystemPrompt(e.target.value)}
                  disabled={convertPhase === 'converting'}
                  placeholder="输入自定义系统提示词"
                />
              ) : (
                <div
                  style={{
                    marginTop: 4, padding: '8px 12px', background: '#fff',
                    border: '1px solid #d9d9d9', borderRadius: 6, color: '#666',
                    fontSize: 13, cursor: 'pointer', whiteSpace: 'nowrap',
                    overflow: 'hidden', textOverflow: 'ellipsis',
                  }}
                  onClick={() => setShowPromptEditor(true)}
                >
                  {convertSystemPrompt || '点击展开编辑提示词'}
                </div>
              )}
              {showPromptEditor && (
                <Button size="small" style={{ marginTop: 4 }} onClick={() => setConvertSystemPrompt(convertMode === 'ontology' ? FILE_TO_ONTOLOGY_MD_DEFAULT_PROMPT : convertMode === 'onto_template' ? FILE_TO_ONTO_TEMPLATE_DEFAULT_PROMPT : convertMode === 'onto_sql' ? FILE_TO_ONTO_SQL_DEFAULT_PROMPT : FILE_TO_MD_DEFAULT_PROMPT)} disabled={convertPhase === 'converting'}>
                  恢复默认
                </Button>
              )}
            </div>

            {/* 操作按钮 */}
            <div style={{ marginTop: 12, display: 'flex', gap: 8 }}>
              {convertPhase === 'config' && (
                <Button type="primary" icon={<PlayCircleOutlined />} onClick={handleStartConvert} disabled={convertFileIds.length === 0 || !convertModelKey}>
                  开始转换
                </Button>
              )}
              {convertPhase === 'converting' && (
                <Button icon={<PauseCircleOutlined />} onClick={handlePauseConvert}>
                  暂停
                </Button>
              )}
              {convertPhase === 'paused' && (
                <Button type="primary" icon={<PlayCircleOutlined />} onClick={handleRetryConvert}>
                  重新开始
                </Button>
              )}
            </div>
          </Card>

          {/* 初始提示 */}
          {convertPhase === 'config' && (
            <Alert type="info" showIcon message={convertMode === 'onto_template'
              ? '请选择源Markdown文件、参考模板、参考样例和AI模型，点击「开始转换」。系统将基于参考模板和样例的格式，将源文件转换为图本体Markdown格式。'
              : convertMode === 'ontology'
              ? '请选择一个或多个源文件（可多选，文件格式不限）和AI转换模型，点击「开始转换」按钮。多个文件的内容将合并后一次性给大模型处理。'
              : convertMode === 'onto_sql'
              ? '请选择本体模型Markdown文件和AI转换模型，点击「开始转换」按钮。系统将基于本体模型自动生成PostgreSQL建表SQL语句。'
              : '请选择一个或多个源文件（可多选，文件格式不限）和AI转换模型，点击「开始转换」按钮。多个文件的内容将合并后一次性给大模型处理。'}
            />
          )}

          {/* 流式输出区域 */}
          {(convertPhase === 'converting' || convertPhase === 'done' || convertPhase === 'paused') && (
            <div>
              <div style={{ marginBottom: 8, display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <Text strong>转换结果</Text>
                {convertPhase === 'done' && (
                  <Tag color="success" style={{ fontSize: 12 }}>转换完成 ({convertStreamContent.length} 字符)</Tag>
                )}
                {convertPhase === 'paused' && (
                  <Tag color="warning" style={{ fontSize: 12 }}>已暂停</Tag>
                )}
                {convertPhase === 'converting' && (
                  <Tag color="processing" style={{ fontSize: 12 }}>转换中...</Tag>
                )}
              </div>
              {convertPhase === 'done' ? (
                convertMode === 'onto_sql' ? (
                  <pre style={{ background: '#f5f5f5', padding: '16px 24px', border: '1px solid #e8e8e8', borderRadius: 8, maxHeight: '50vh', overflow: 'auto', fontFamily: 'Consolas, Monaco, "Courier New", monospace', fontSize: 13, lineHeight: 1.7, whiteSpace: 'pre-wrap', wordBreak: 'break-all', margin: 0 }}>
                    {convertStreamContent}
                  </pre>
                ) : (
                  <div style={{ maxHeight: '50vh', overflow: 'auto', padding: '16px 24px', border: '1px solid #e8e8e8', borderRadius: 8 }}>
                    <div className="markdown-preview">
                      <ReactMarkdown remarkPlugins={[remarkGfm]}>{convertStreamContent}</ReactMarkdown>
                    </div>
                    <style>{`
                      .markdown-preview { font-size: 14px; line-height: 1.8; color: #333; }
                      .markdown-preview h1 { font-size: 24px; font-weight: 700; border-bottom: 1px solid #e8e8e8; padding-bottom: 8px; margin: 24px 0 16px; }
                      .markdown-preview h2 { font-size: 20px; font-weight: 600; border-bottom: 1px solid #f0f0f0; padding-bottom: 6px; margin: 20px 0 12px; }
                      .markdown-preview h3 { font-size: 16px; font-weight: 600; margin: 16px 0 8px; }
                      .markdown-preview p { margin: 8px 0; }
                      .markdown-preview ul, .markdown-preview ol { padding-left: 24px; margin: 8px 0; }
                      .markdown-preview li { margin: 4px 0; }
                      .markdown-preview code { background: #f5f5f5; padding: 2px 6px; border-radius: 3px; font-size: 13px; color: #c7254e; }
                      .markdown-preview pre { background: #f5f5f5; padding: 16px; border-radius: 6px; overflow-x: auto; }
                      .markdown-preview pre code { background: none; color: inherit; padding: 0; }
                      .markdown-preview blockquote { border-left: 4px solid #d9d9d9; padding: 8px 16px; margin: 8px 0; color: #666; background: #fafafa; border-radius: 0 4px 4px 0; }
                      .markdown-preview table { border-collapse: collapse; width: 100%; margin: 12px 0; }
                      .markdown-preview th, .markdown-preview td { border: 1px solid #e8e8e8; padding: 8px 12px; text-align: left; }
                      .markdown-preview th { background: #fafafa; font-weight: 600; }
                      .markdown-preview a { color: #1890ff; }
                      .markdown-preview hr { border: none; border-top: 1px solid #e8e8e8; margin: 16px 0; }
                    `}</style>
                  </div>
                )
              ) : (
                <div style={{
                  background: '#1e1e1e', color: '#d4d4d4', padding: 16, borderRadius: 8,
                  fontSize: 13, lineHeight: 1.7, maxHeight: '50vh', overflow: 'auto',
                  fontFamily: 'Consolas, Monaco, "Courier New", monospace',
                  whiteSpace: 'pre-wrap', wordBreak: 'break-all',
                }}>
                  {convertStreamContent || <span style={{ color: '#888' }}>等待 AI 模型响应...</span>}
                  {convertPhase === 'converting' && <span style={{ borderRight: '2px solid #1677ff', marginLeft: 2 }}>&nbsp;</span>}
                  <div ref={convertStreamEndRef} />
                </div>
              )}
              {convertPhase === 'done' && (
                <div style={{ marginTop: 12, display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
                  <Button type="primary" icon={<SaveOutlined />} onClick={handleSaveConvertResult} loading={convertSaving}>
                    {convertMode === 'onto_sql' ? '保存SQL文件' : '保存Markdown文件'}
                  </Button>
                  <Button icon={<CloseOutlined />} onClick={() => setConvertModalVisible(false)}>
                    关闭
                  </Button>
                </div>
              )}
            </div>
          )}
        </Space>
      </Modal>

      {/* 新建文件夹对话框 */}
      <Modal
        open={folderModalVisible}
        title="新建文件夹"
        okText="确定"
        cancelText="取消"
        onOk={handleCreateFolder}
        onCancel={() => { setFolderModalVisible(false); setNewFolderName(''); }}
        destroyOnClose
      >
        <Input
          placeholder="请输入文件夹名称"
          value={newFolderName}
          onChange={e => setNewFolderName(e.target.value)}
          onPressEnter={handleCreateFolder}
          prefix={<FolderOutlined />}
          autoFocus
        />
      </Modal>
    </div>
  );
};

export default UnstructuredDataPage;