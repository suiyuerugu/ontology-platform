import React, { useState, useEffect, useCallback, useRef } from 'react';
import {
  Card, Tabs, Table, Select, Space, Tag, Typography, Input, Button,
  Spin, Empty, Statistic, Row, Col, Alert, Tooltip,
  message, Divider, Badge, Descriptions,
} from 'antd';
import {
  ApartmentOutlined, TableOutlined, SearchOutlined, CodeOutlined,
  DatabaseOutlined, InfoCircleOutlined, ReloadOutlined,
  CopyOutlined, ExpandOutlined, SafetyCertificateOutlined,
  ArrowRightOutlined,
} from '@ant-design/icons';
import { listTasks } from '@/api/instantiation';
import { executeSparqlQuery, getObjectTypes, getLinkTypes, getRulesByOntology } from '@/api/ontology';

const { Text } = Typography;
const { TextArea } = Input;

/** 节点颜色方案 */
const NODE_COLORS = [
  '#1677ff', '#722ed1', '#13c2c2', '#eb2f96', '#fa8c16',
  '#52c41a', '#2f54eb', '#faad14', '#f5222d', '#1d39c4',
  '#9254de', '#36cfc9', '#ff85c0', '#ffc53d', '#73d13d',
];

interface InstantiatedVersion {
  id: string;
  taskId: string;
  name: string;
  ontologyId: string;
  version?: string;
  jenaModelName?: string;
  status?: string;
  description?: string;
  createdAt?: string;
  resultInfo?: string;
}

/** SPARQL 查询预设模板 */
const SPARQL_TEMPLATES = [
  {
    label: '所有类',
    query: `PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX owl: <http://www.w3.org/2002/07/owl#>

SELECT DISTINCT ?class ?label ?parentClass ?classType WHERE {
  ?class a owl:Class .
  FILTER(isURI(?class))
  FILTER(!STRSTARTS(STR(?class), "http://www.w3.org/2002/07/owl#"))
  FILTER(!STRSTARTS(STR(?class), "http://www.w3.org/1999/02/22-rdf-syntax-ns#"))
  FILTER(!STRSTARTS(STR(?class), "http://www.w3.org/2000/01/rdf-schema#"))
  OPTIONAL { ?class rdfs:label ?label }
  OPTIONAL { ?class rdfs:subClassOf ?parentClass . FILTER(isURI(?parentClass)) FILTER(!STRSTARTS(STR(?parentClass), "http://www.w3.org/")) }
  BIND(IF(EXISTS { ?child rdfs:subClassOf ?class }, IF(BOUND(?parentClass), "中间类", "超类"), IF(BOUND(?parentClass), "继承类", "独立类")) AS ?classType)
}
ORDER BY ?class
LIMIT 500`,
  },
  {
    label: '所有实例',
    query: `PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\n\nSELECT ?instance ?type WHERE {\n  ?instance a ?type .\n  FILTER(!isBlank(?instance))\n}\nLIMIT 200`,
  },
  {
    label: '类实例统计',
    query: `PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\n\nSELECT ?type (COUNT(?instance) AS ?count) WHERE {\n  ?instance a ?type .\n  FILTER(!isBlank(?instance))\n}\nGROUP BY ?type\nORDER BY DESC(?count)\nLIMIT 50`,
  },
  {
    label: '所有对象属性',
    query: `PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\nPREFIX owl: <http://www.w3.org/2002/07/owl#>\n\nSELECT DISTINCT ?prop ?label WHERE {\n  { ?prop a owl:ObjectProperty }\n  UNION\n  { ?s ?prop ?o . FILTER(!isLiteral(?o)) FILTER(!isBlank(?o)) FILTER(STR(?prop) != "http://www.w3.org/1999/02/22-rdf-syntax-ns#type") }\n  OPTIONAL { ?prop rdfs:label ?label }\n}\nLIMIT 100`,
  },
  {
    label: '所有数据属性',
    query: `PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>\nPREFIX owl: <http://www.w3.org/2002/07/owl#>\n\nSELECT DISTINCT ?prop ?label WHERE {\n  { ?prop a owl:DatatypeProperty }\n  UNION\n  { ?s ?prop ?o . FILTER(isLiteral(?o)) FILTER(STR(?prop) != "http://www.w3.org/1999/02/22-rdf-syntax-ns#type") }\n  OPTIONAL { ?prop rdfs:label ?label }\n}\nLIMIT 100`,
  },
  {
    label: 'SWRL规则',
    query: `PREFIX swrl: <http://www.w3.org/2003/11/swrl#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>

SELECT ?rule ?label
  (GROUP_CONCAT(DISTINCT ?className; separator=" | ") AS ?classNames)
  (GROUP_CONCAT(DISTINCT ?class; separator=" | ") AS ?classIris)
  (GROUP_CONCAT(DISTINCT ?bodyAtomStr; separator=" ∧ ") AS ?bodyExpr)
  (GROUP_CONCAT(DISTINCT ?headAtomStr; separator=", ") AS ?headExpr)
WHERE {
  ?rule a swrl:Imp .
  OPTIONAL { ?rule rdfs:label ?label }
  OPTIONAL {
    ?rule swrl:body ?bodyList .
    ?bodyList rdf:rest*/rdf:first ?bodyAtom .
    {
      ?bodyAtom a swrl:ClassAtom .
      ?bodyAtom swrl:classPredicate ?bodyClass .
      BIND(STR(?bodyClass) AS ?bodyAtomStr)
    } UNION {
      ?bodyAtom a swrl:DatavaluedPropertyAtom .
      ?bodyAtom swrl:propertyPredicate ?bodyProp .
      ?bodyAtom swrl:argument1 ?bodyArg1 .
      ?bodyAtom swrl:argument2 ?bodyArg2 .
      BIND(CONCAT("data:", STR(?bodyProp), "(", STR(?bodyArg1), ",", STR(?bodyArg2), ")") AS ?bodyAtomStr)
    } UNION {
      ?bodyAtom a swrl:IndividualPropertyAtom .
      ?bodyAtom swrl:propertyPredicate ?bodyProp .
      ?bodyAtom swrl:argument1 ?bodyArg1 .
      ?bodyAtom swrl:argument2 ?bodyArg2 .
      BIND(CONCAT("obj:", STR(?bodyProp), "(", STR(?bodyArg1), ",", STR(?bodyArg2), ")") AS ?bodyAtomStr)
    } UNION {
      ?bodyAtom a swrl:BuiltinAtom .
      ?bodyAtom swrl:builtin ?bodyBuiltin .
      BIND(CONCAT("builtin:", STR(?bodyBuiltin)) AS ?bodyAtomStr)
    }
  }
  OPTIONAL {
    ?rule swrl:head ?headList .
    ?headList rdf:rest*/rdf:first ?headAtom .
    {
      ?headAtom a swrl:ClassAtom .
      ?headAtom swrl:classPredicate ?headClass .
      BIND(STR(?headClass) AS ?headAtomStr)
    } UNION {
      ?headAtom a swrl:DatavaluedPropertyAtom .
      ?headAtom swrl:propertyPredicate ?headProp .
      ?headAtom swrl:argument1 ?headArg1 .
      ?headAtom swrl:argument2 ?headArg2 .
      BIND(CONCAT("data:", STR(?headProp), "(", STR(?headArg1), ",", STR(?headArg2), ")") AS ?headAtomStr)
    } UNION {
      ?headAtom a swrl:IndividualPropertyAtom .
      ?headAtom swrl:propertyPredicate ?headProp .
      ?headAtom swrl:argument1 ?headArg1 .
      ?headAtom swrl:argument2 ?headArg2 .
      BIND(CONCAT("obj:", STR(?headProp), "(", STR(?headArg1), ",", STR(?headArg2), ")") AS ?headAtomStr)
    }
  }
  OPTIONAL {
    {
      ?rule swrl:body ?bList .
      ?bList rdf:rest*/rdf:first ?a .
      ?a a swrl:ClassAtom .
      ?a swrl:classPredicate ?class .
    } UNION {
      ?rule swrl:head ?hList .
      ?hList rdf:rest*/rdf:first ?a .
      ?a a swrl:ClassAtom .
      ?a swrl:classPredicate ?class .
    }
    OPTIONAL { ?class rdfs:label ?className }
  }
}
GROUP BY ?rule ?label
LIMIT 100`,
  },
  {
    label: 'SWRL规则详情',
    query: `PREFIX swrl: <http://www.w3.org/2003/11/swrl#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>

SELECT ?rule ?label
  (GROUP_CONCAT(DISTINCT ?bodyDetail; separator=" | ") AS ?bodyAtoms)
  (GROUP_CONCAT(DISTINCT ?headDetail; separator=" | ") AS ?headAtoms)
WHERE {
  ?rule a swrl:Imp .
  OPTIONAL { ?rule rdfs:label ?label }
  OPTIONAL {
    ?rule swrl:body ?bodyList .
    ?bodyList rdf:rest*/rdf:first ?bodyAtom .
    {
      ?bodyAtom a swrl:ClassAtom .
      ?bodyAtom swrl:classPredicate ?bodyClass .
      ?bodyAtom swrl:argument1 ?bodyArg1 .
      BIND(CONCAT("ClassAtom(", STR(?bodyClass), ", ", STR(?bodyArg1), ")") AS ?bodyDetail)
    } UNION {
      ?bodyAtom a swrl:DatavaluedPropertyAtom .
      ?bodyAtom swrl:propertyPredicate ?bodyProp .
      ?bodyAtom swrl:argument1 ?bodyArg1 .
      ?bodyAtom swrl:argument2 ?bodyArg2 .
      BIND(CONCAT("DataProp(", STR(?bodyProp), ", ", STR(?bodyArg1), ", ", STR(?bodyArg2), ")") AS ?bodyDetail)
    } UNION {
      ?bodyAtom a swrl:IndividualPropertyAtom .
      ?bodyAtom swrl:propertyPredicate ?bodyProp .
      ?bodyAtom swrl:argument1 ?bodyArg1 .
      ?bodyAtom swrl:argument2 ?bodyArg2 .
      BIND(CONCAT("ObjProp(", STR(?bodyProp), ", ", STR(?bodyArg1), ", ", STR(?bodyArg2), ")") AS ?bodyDetail)
    } UNION {
      ?bodyAtom a swrl:BuiltinAtom .
      ?bodyAtom swrl:builtin ?bodyBuiltin .
      BIND(CONCAT("Builtin(", STR(?bodyBuiltin), ")") AS ?bodyDetail)
    }
  }
  OPTIONAL {
    ?rule swrl:head ?headList .
    ?headList rdf:rest*/rdf:first ?headAtom .
    {
      ?headAtom a swrl:ClassAtom .
      ?headAtom swrl:classPredicate ?headClass .
      ?headAtom swrl:argument1 ?headArg1 .
      BIND(CONCAT("ClassAtom(", STR(?headClass), ", ", STR(?headArg1), ")") AS ?headDetail)
    } UNION {
      ?headAtom a swrl:DatavaluedPropertyAtom .
      ?headAtom swrl:propertyPredicate ?headProp .
      ?headAtom swrl:argument1 ?headArg1 .
      ?headAtom swrl:argument2 ?headArg2 .
      BIND(CONCAT("DataProp(", STR(?headProp), ", ", STR(?headArg1), ", ", STR(?headArg2), ")") AS ?headDetail)
    } UNION {
      ?headAtom a swrl:IndividualPropertyAtom .
      ?headAtom swrl:propertyPredicate ?headProp .
      ?headAtom swrl:argument1 ?headArg1 .
      ?headAtom swrl:argument2 ?headArg2 .
      BIND(CONCAT("ObjProp(", STR(?headProp), ", ", STR(?headArg1), ", ", STR(?headArg2), ")") AS ?headDetail)
    }
  }
}
GROUP BY ?rule ?label
LIMIT 100`,
  },
  {
    label: 'SWRL规则涉及的类',
    query: `PREFIX swrl: <http://www.w3.org/2003/11/swrl#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
PREFIX owl: <http://www.w3.org/2002/07/owl#>

SELECT DISTINCT ?rule ?label ?class ?className ?prop ?propName WHERE {
  ?rule a swrl:Imp .
  OPTIONAL { ?rule rdfs:label ?label }
  {
    ?rule swrl:body ?bodyList .
    ?bodyList rdf:rest*/rdf:first ?atom .
    { ?atom a swrl:ClassAtom . ?atom swrl:classPredicate ?class . OPTIONAL { ?class rdfs:label ?className } }
    UNION
    { ?atom a swrl:IndividualPropertyAtom . ?atom swrl:propertyPredicate ?prop . OPTIONAL { ?prop rdfs:label ?propName } }
    UNION
    { ?atom a swrl:DatavaluedPropertyAtom . ?atom swrl:propertyPredicate ?prop . OPTIONAL { ?prop rdfs:label ?propName } }
  } UNION {
    ?rule swrl:head ?headList .
    ?headList rdf:rest*/rdf:first ?atom .
    { ?atom a swrl:ClassAtom . ?atom swrl:classPredicate ?class . OPTIONAL { ?class rdfs:label ?className } }
    UNION
    { ?atom a swrl:IndividualPropertyAtom . ?atom swrl:propertyPredicate ?prop . OPTIONAL { ?prop rdfs:label ?propName } }
    UNION
    { ?atom a swrl:DatavaluedPropertyAtom . ?atom swrl:propertyPredicate ?prop . OPTIONAL { ?prop rdfs:label ?propName } }
  }
}
LIMIT 200`,
  },
  {
    label: 'SWRL诊断',
    query: `PREFIX swrl: <http://www.w3.org/2003/11/swrl#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>

SELECT ?rule ?p ?o WHERE {
  ?rule a swrl:Imp .
  ?rule ?p ?o .
}
LIMIT 500`,
  },
  {
    label: 'SWRL List结构',
    query: `PREFIX swrl: <http://www.w3.org/2003/11/swrl#>
PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>

SELECT ?rule ?listNode ?pred ?obj WHERE {
  ?rule a swrl:Imp .
  { ?rule swrl:body ?headNode . } UNION { ?rule swrl:head ?headNode . }
  ?headNode rdf:rest* ?listNode .
  { ?listNode rdf:first ?obj . BIND("rdf:first" AS ?pred) }
  UNION
  { ?listNode rdf:rest ?obj . BIND("rdf:rest" AS ?pred) }
}
LIMIT 500`,
  },
  {
    label: '命名个体',
    query: `PREFIX owl: <http://www.w3.org/2002/07/owl#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>

SELECT ?individual ?label ?type WHERE {
  ?individual a owl:NamedIndividual .
  OPTIONAL { ?individual rdfs:label ?label }
  OPTIONAL { ?individual a ?type . FILTER(?type != owl:NamedIndividual) }
}
LIMIT 200`,
  },
  {
    label: '三元组总数',
    query: `SELECT (COUNT(*) AS ?total) WHERE {\n  ?s ?p ?o .\n}`,
  },
  {
    label: '所有三元组',
    query: `SELECT ?s ?p ?o WHERE {\n  ?s ?p ?o .\n  FILTER(!isBlank(?s))\n}\nLIMIT 500`,
  },
];

export default function DataBrowserPage() {
  const [ontologies, setOntologies] = useState<InstantiatedVersion[]>([]);
  const [selectedOntologyId, setSelectedOntologyId] = useState<string>('');
  const [loading, setLoading] = useState(false);

  // 元数据
  const [metadataLoading, setMetadataLoading] = useState(false);
  const [classStats, setClassStats] = useState<any[]>([]);
  const [tripleCount, setTripleCount] = useState<number | null>(null);
  const [instanceCount, setInstanceCount] = useState<number | null>(null);

  // Schema 图可视化
  const [schemaClasses, setSchemaClasses] = useState<any[]>([]);
  const [schemaProperties, setSchemaProperties] = useState<any[]>([]);
  const [schemaLoading, setSchemaLoading] = useState(false);
  const [viewMode, setViewMode] = useState<'graph' | 'tree'>('tree');
  const graphContainerRef = useRef<HTMLDivElement>(null);
  const graphRef = useRef<any>(null);

  // SPARQL
  const [sparqlQuery, setSparqlQuery] = useState(SPARQL_TEMPLATES[0].query);
  const [sparqlResult, setSparqlResult] = useState<any>(null);
  const [sparqlLoading, setSparqlLoading] = useState(false);

  // 实例浏览
  const [selectedClass, setSelectedClass] = useState<string>('');
  const [instanceData, setInstanceData] = useState<any[]>([]);
  const [instanceColumns, setInstanceColumns] = useState<any[]>([]);
  const [instanceLoading, setInstanceLoading] = useState(false);

  // SWRL 规则浏览
  const [rulesLoading, setRulesLoading] = useState(false);
  const [rulesData, setRulesData] = useState<any[]>([]);
  const [swrlSparqlRules, setSwrlSparqlRules] = useState<any[]>([]);
  const [swrlDetailRules, setSwrlDetailRules] = useState<any[]>([]);
  const [swrlStats, setSwrlStats] = useState({ dbSwrlCount: 0, tdb2SwrlCount: 0 });
  const [swrlDetailLoading, setSwrlDetailLoading] = useState(false);
  const [swrlActiveCard, setSwrlActiveCard] = useState<string | null>(null); // 'tdb2' | 'db' | null

  // 数据属性（Schema Tab 中展示）
  const [dataProperties, setDataProperties] = useState<any[]>([]);
  const [dataPropertiesLoading, setDataPropertiesLoading] = useState(false);

  const selectedOntology = ontologies.find(o => o.id === selectedOntologyId);

  /** 获取当前选中版本的 Jena 命名图名称（selectedOntologyId 本身就是 jenaModelName） */
  const getJenaModelName = (): string => {
    const inst = ontologies.find(o => o.id === selectedOntologyId);
    return inst?.jenaModelName || inst?.ontologyId || selectedOntologyId;
  };

  // 加载已完成的实例化版本列表（直接读取实例化管理列表）
  const loadOntologies = useCallback(async () => {
    setLoading(true);
    try {
      const tasks = await listTasks();
      // 直接筛选已完成的实例化任务
      const completedTasks = tasks.filter((t: any) => t.status === 'COMPLETED');

      const list: InstantiatedVersion[] = completedTasks.map((t: any) => ({
        id: t.jenaModelName || t.id,
        taskId: t.id,
        name: t.name || '未命名版本',
        ontologyId: t.ontologyId,
        version: t.version,
        jenaModelName: t.jenaModelName,
        status: t.status,
        description: t.description,
        createdAt: t.createdAt,
        resultInfo: t.resultInfo,
      }));

      setOntologies(list);
      if (list.length > 0 && !selectedOntologyId) {
        setSelectedOntologyId(list[0].id);
      }
    } catch (err) {
      console.error('加载实例化版本列表失败:', err);
    } finally {
      setLoading(false);
    }
  }, [selectedOntologyId]);

  useEffect(() => {
    loadOntologies();
  }, []);

  // 选择本体后加载元数据
  useEffect(() => {
    if (!selectedOntologyId) return;
    loadMetadata();
    loadSchemaData();
    loadRulesData();
    loadDataProperties();
  }, [selectedOntologyId]);

  const loadMetadata = async () => {
    setMetadataLoading(true);
    try {
      const modelName = getJenaModelName();
      // 并行查询统计信息
      // SPARQL_TEMPLATES 索引: 2=类实例统计, 11=三元组总数, 1=所有实例
      const [statsResult, tripleResult, instanceResult] = await Promise.all([
        executeSparqlQuery(modelName, SPARQL_TEMPLATES[2].query).catch(() => null),
        executeSparqlQuery(modelName, SPARQL_TEMPLATES[11].query).catch(() => null),
        executeSparqlQuery(modelName, SPARQL_TEMPLATES[1].query).catch(() => null),
      ]);

      if (statsResult?.success && statsResult?.bindings) {
        setClassStats(statsResult.bindings);
        // 默认选中实例数最多的类
        if (statsResult.bindings.length > 0 && !selectedClass) {
          loadInstancesForClass(statsResult.bindings[0].type);
        }
      }
      if (tripleResult?.success && tripleResult?.bindings?.[0]?.total) {
        setTripleCount(Number(tripleResult.bindings[0].total));
      }
      if (instanceResult?.success && instanceResult?.bindings) {
        setInstanceCount(instanceResult.bindings.length);
      }
    } catch (err) {
      console.error('加载元数据失败:', err);
    } finally {
      setMetadataLoading(false);
    }
  };

  const loadSchemaData = async () => {
    setSchemaLoading(true);
    try {
      const inst = ontologies.find(o => o.id === selectedOntologyId);
      const ontologyId = inst?.ontologyId || selectedOntologyId;
      const [classes, properties] = await Promise.all([
        getObjectTypes(ontologyId).catch(() => []),
        getLinkTypes(ontologyId).catch(() => []),
      ]);
      setSchemaClasses(classes || []);
      setSchemaProperties(properties || []);
    } catch (err) {
      console.error('加载 Schema 失败:', err);
      setSchemaClasses([]);
      setSchemaProperties([]);
    } finally {
      setSchemaLoading(false);
    }
  };

  // 加载 SWRL 规则数据
  const loadRulesData = async () => {
    if (!selectedOntologyId) return;
    setRulesLoading(true);
    try {
      const modelName = getJenaModelName();
      const inst = ontologies.find(o => o.id === selectedOntologyId);
      // 并行从 DB 和 SPARQL 查询规则
      const [dbRules, sparqlResult] = await Promise.all([
        getRulesByOntology(inst?.ontologyId || selectedOntologyId).catch(() => []),
        executeSparqlQuery(modelName, SPARQL_TEMPLATES[5].query).catch(() => null),
      ]);
      setRulesData(dbRules || []);
      if (sparqlResult?.success && sparqlResult?.bindings) {
        setSwrlSparqlRules(sparqlResult.bindings);
      } else {
        setSwrlSparqlRules([]);
      }

      // 计算 SWRL 统计
      const dbSwrlCount = (dbRules || []).filter((r: any) => r.type === 'SWRL' || r.swrlRule).length;
      const tdb2SwrlCount = sparqlResult?.bindings?.length || 0;
      setSwrlStats({ dbSwrlCount, tdb2SwrlCount });
    } catch (err) {
      console.error('加载规则数据失败:', err);
      setRulesData([]);
      setSwrlSparqlRules([]);
    } finally {
      setRulesLoading(false);
    }
  };

  // 加载 SWRL 规则详情（包含 body/head 原子）
  const loadSwrlDetails = async () => {
    if (!selectedOntologyId) return;
    setSwrlDetailLoading(true);
    try {
      const modelName = getJenaModelName();
      const result = await executeSparqlQuery(modelName, SPARQL_TEMPLATES[6].query);
      if (result?.success && result?.bindings) {
        setSwrlDetailRules(result.bindings);
      } else {
        setSwrlDetailRules([]);
      }
    } catch {
      setSwrlDetailRules([]);
    } finally {
      setSwrlDetailLoading(false);
    }
  };

  // 加载数据属性
  const loadDataProperties = async () => {
    if (!selectedOntologyId) return;
    setDataPropertiesLoading(true);
    try {
      const modelName = getJenaModelName();
      const result = await executeSparqlQuery(modelName, SPARQL_TEMPLATES[4].query);
      if (result?.success && result?.bindings) {
        setDataProperties(result.bindings);
      } else {
        setDataProperties([]);
      }
    } catch {
      setDataProperties([]);
    } finally {
      setDataPropertiesLoading(false);
    }
  };

  // 加载某个类的所有实例及其属性
  const loadInstancesForClass = async (classIri: string | undefined) => {
    if (!classIri) {
      setSelectedClass('');
      setInstanceData([]);
      setInstanceColumns([]);
      return;
    }
    setSelectedClass(classIri);
    setInstanceLoading(true);
    try {
      // 确保 IRI 不带多余尖括号
      const cleanIri = classIri.replace(/^<|>$/g, '');
      // 修改查询：使用 OPTIONAL 使属性查询可选，这样即使实例没有属性也能显示
      const query = `PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>\n\nSELECT ?instance ?property ?value WHERE {\n  ?instance a <${cleanIri}> .\n  OPTIONAL {\n    ?instance ?property ?value .\n    FILTER(!STRSTARTS(STR(?property), "http://www.w3.org/1999/02/22-rdf-syntax-ns#"))\n  }\n}\nLIMIT 500`;
      console.log('[DataBrowser] SPARQL query:', query);
      const modelName = getJenaModelName();
      const result = await executeSparqlQuery(modelName, query);
      console.log('[DataBrowser] SPARQL result:', result);
      // 详细打印每行数据
      if (result?.bindings) {
        console.log('[DataBrowser] 返回行数:', result.bindings.length);
        result.bindings.slice(0, 20).forEach((row: any, i: number) => {
          console.log(`[DataBrowser] 行${i}: instance=${row.instance}, property=${row.property}, value=${row.value}`);
        });
      }

      // 检查是否只有实例声明，没有属性值
      const instancesWithNoProps = result?.bindings?.filter((row: any) => !row.property && !row.value).length || 0;
      const instancesWithProps = result?.bindings?.filter((row: any) => row.property && row.value).length || 0;
      console.log(`[DataBrowser] 有属性值的行: ${instancesWithProps}, 无属性值的行: ${instancesWithNoProps}`);
      if (result?.success && result?.bindings && result.bindings.length > 0) {
        // 将三元组转换为表格形式：行=实例，列=属性
        const instanceMap = new Map<string, Record<string, string>>();
        const allProps = new Set<string>();
        for (const row of result.bindings) {
          if (!row.instance) continue;
          const inst = shortenUri(row.instance);
          // 确保 instanceMap 中存在该实例（即使没有属性）
          if (!instanceMap.has(inst)) {
            instanceMap.set(inst, { '_instance': row.instance });
          }
          // 如果有属性和值，则添加
          if (row.property && row.value != null) {
            const prop = shortenUri(row.property) || row.property;
            const value = shortenUri(row.value);
            allProps.add(prop);
            instanceMap.get(inst)![prop] = value;
          }
        }
        const propsArr = Array.from(allProps).filter(p => p);
        setInstanceColumns([
          { title: '实例', dataIndex: '_instance', key: '_instance', ellipsis: true, width: 200,
            render: (v: string) => <Tooltip title={v}><Text copyable style={{ fontSize: 12 }}>{shortenUri(v)}</Text></Tooltip> },
          ...propsArr.map(p => ({
            title: p, dataIndex: p, key: p, ellipsis: true, width: 180,
            render: (v: string) => v != null ? <Tooltip title={v}><Text style={{ fontSize: 12 }}>{v}</Text></Tooltip> : <Text type="secondary">-</Text>,
          })),
        ]);
        setInstanceData(
          Array.from(instanceMap.entries()).map(([inst, props]) => ({
            key: inst,
            ...props,
          }))
        );
      } else if (result?.success) {
        setInstanceColumns([]);
        setInstanceData([]);
      } else {
        message.error(`查询失败: ${result?.error || result?.message || '未知错误'}`);
        setInstanceColumns([]);
        setInstanceData([]);
      }
    } catch (err) {
      message.error('加载实例数据失败');
      console.error(err);
      setInstanceColumns([]);
      setInstanceData([]);
    } finally {
      setInstanceLoading(false);
    }
  };

  // SPARQL 查询
  const handleRunSparql = async () => {
    if (!selectedOntologyId || !sparqlQuery.trim()) return;
    setSparqlLoading(true);
    setSparqlResult(null);
    try {
      const modelName = getJenaModelName();
      const result = await executeSparqlQuery(modelName, sparqlQuery);
      setSparqlResult(result);
    } catch (err: any) {
      setSparqlResult({ error: true, message: err.message });
    } finally {
      setSparqlLoading(false);
    }
  };

  // G6 图渲染
  useEffect(() => {
    if (viewMode !== 'graph' || schemaClasses.length === 0) return;
    renderSchemaGraph();
    return () => {
      if (graphRef.current) {
        graphRef.current.destroy();
        graphRef.current = null;
      }
    };
  }, [viewMode, schemaClasses, schemaProperties]);

  const renderSchemaGraph = async () => {
    if (!graphContainerRef.current || schemaClasses.length === 0) return;

    try {
      const { Graph: G6Graph } = await import('@antv/g6');
      if (graphRef.current) {
        graphRef.current.destroy();
        graphRef.current = null;
      }

      const classColorMap: Record<string, string> = {};
      schemaClasses.forEach((cls: any, i: number) => {
        classColorMap[cls.iri || cls.id] = NODE_COLORS[i % NODE_COLORS.length];
      });

      const nodes = schemaClasses.map((cls: any, i: number) => {
        const label = cls.label || cls.iri?.split('/').pop() || `Class${i}`;
        const color = NODE_COLORS[i % NODE_COLORS.length];
        const isRoot = !cls.parentIri;
        return {
          id: cls.iri || cls.id || `class-${i}`,
          label,
          data: { ...cls, color },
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
            size: isRoot ? 50 : 36,
          },
          type: 'circle',
        };
      });

      const edges: any[] = [];

      // 对象属性边
      schemaProperties.forEach((prop: any, i: number) => {
        const sourceNode = schemaClasses.find((c: any) =>
          c.label === (prop.sourceType || prop.domain) || c.iri === (prop.sourceType || prop.domain)
        );
        const targetNode = schemaClasses.find((c: any) =>
          c.label === (prop.targetType || prop.range) || c.iri === (prop.targetType || prop.range)
        );
        if (!sourceNode || !targetNode) return;
        const edgeColor = classColorMap[sourceNode.iri || sourceNode.id] || '#666';
        edges.push({
          id: `edge-${i}`,
          source: sourceNode.iri || sourceNode.id,
          target: targetNode.iri || targetNode.id,
          label: prop.label || prop.iri?.split('/').pop() || '',
          data: prop,
          style: {
            stroke: edgeColor,
            lineWidth: 1.5,
            opacity: 0.7,
            endArrow: true,
            endArrowFill: edgeColor,
            endArrowSize: 6,
            labelText: prop.label || prop.iri?.split('/').pop() || '',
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
      schemaClasses.forEach((cls: any, i: number) => {
        if (cls.parentIri) {
          const parentNode = schemaClasses.find((c: any) => c.iri === cls.parentIri || c.label === cls.parentIri);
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

      const hasInheritance = schemaClasses.some((c: any) => c.parentIri);
      const layoutConfig = hasInheritance
        ? { type: 'dagre', rankdir: 'TB', nodesep: 40, ranksep: 80, preventOverlap: true }
        : { type: 'force', preventOverlap: true, nodeSpacing: 50, linkDistance: 200, nodeStrength: -300, edgeStrength: 50, collideStrength: 0.8 };

      const graph = new G6Graph({
        container: graphContainerRef.current,
        autoFit: 'view',
        data: { nodes, edges },
        layout: layoutConfig,
        node: {
          style: { labelText: (d: any) => d.label || '', labelPlacement: 'center' },
          state: {
            selected: { lineWidth: 3, shadowBlur: 12, shadowColor: 'rgba(22,119,255,0.4)' },
            hover: { lineWidth: 3, shadowBlur: 12, shadowColor: 'rgba(22,119,255,0.3)' },
          },
        },
        edge: {
          style: { endArrow: true },
          state: { selected: { lineWidth: 3, stroke: '#1677ff' } },
        },
        behaviors: ['drag-canvas', 'zoom-canvas', 'drag-element', 'click-select'],
        plugins: [{
          type: 'tooltip',
          getContent: (e: any) => {
            const model = e.target?.getModel?.();
            if (!model?.data) return '';
            const d = model.data;
            const items: string[] = [`<b>${d.label}</b>`];
            if (d.iri) items.push(`<span style="color:#999">${d.iri}</span>`);
            if (d.description) items.push(d.description);
            if (d.sourceType && d.targetType) items.push(`<span style="color:#888">${d.sourceType} → ${d.targetType}</span>`);
            return `<div style="padding:8px 12px;font-size:12px;line-height:1.8">${items.join('<br/>')}</div>`;
          },
        }],
      });

      graph.render();
      try { (graph as any).fitView(40); } catch { /* ignore */ }
      graphRef.current = graph;
    } catch (e) {
      console.error('G6 渲染失败:', e);
    }
  };

  const shortenUri = (uri: string): string => {
    if (!uri) return '';
    // 移除尖括号
    const clean = uri.replace(/^<|>$/g, '');
    const lastSlash = clean.lastIndexOf('/');
    const lastHash = clean.lastIndexOf('#');
    const idx = Math.max(lastSlash, lastHash);
    if (idx > 0 && idx < clean.length - 1) {
      return clean.substring(idx + 1);
    }
    return clean;
  };

  // 构建类继承树
  const buildClassTree = (classes: any[]): any[] => {
    const map = new Map<string, any>();
    const roots: any[] = [];

    classes.forEach((cls: any, i: number) => {
      const key = cls.iri || cls.id || `class-${i}`;
      map.set(key, { ...cls, key, children: [] as any[] });
    });

    classes.forEach((cls: any, i: number) => {
      const key = cls.iri || cls.id || `class-${i}`;
      const node = map.get(key)!;
      if (cls.parentIri && map.has(cls.parentIri)) {
        map.get(cls.parentIri)!.children.push(node);
      } else {
        roots.push(node);
      }
    });

    return roots;
  };

  const renderTreeNodes = (nodes: any[]): React.ReactNode => {
    return nodes.map((node, idx) => {
      // 验证 IRI 是否有效（必须是 http:// 或 https:// 开头的 URL）
      const validIri = node.iri && (node.iri.startsWith('http://') || node.iri.startsWith('https://')) ? node.iri : null;
      // 尝试从 classStats 中查找匹配的 IRI（TDB2 中的实际 IRI）
      const matchedStat = !validIri ? classStats.find((s: any) => {
        const statIri = s.type;
        const statShortName = shortenUri(statIri);
        return statShortName === node.label || statShortName === shortenUri(node.iri || '');
      }) : null;
      const actualIri = validIri || matchedStat?.type;

      return (
        <div key={node.key || idx} style={{ marginBottom: 4 }}>
          <div
            style={{
              padding: '6px 12px',
              borderRadius: 6,
              background: actualIri ? '#fafafa' : '#f5f5f5',
              border: '1px solid #e8e8e8',
              cursor: actualIri ? 'pointer' : 'not-allowed',
              display: 'inline-flex',
              alignItems: 'center',
              gap: 6,
              transition: 'all 0.2s',
              opacity: actualIri ? 1 : 0.6,
            }}
            onClick={() => {
              if (actualIri) {
                loadInstancesForClass(actualIri);
              } else {
                message.warning(`类 "${node.label}" 缺少有效的 IRI，无法查询实例数据`);
              }
            }}
          >
            <div style={{
              width: 10, height: 10, borderRadius: '50%',
              background: NODE_COLORS[(schemaClasses.findIndex((c: any) =>
                (c.iri || c.id) === (node.iri || node.id)
              )) % NODE_COLORS.length] || '#1677ff',
            }} />
            <Text strong style={{ fontSize: 13 }}>{node.label || shortenUri(node.iri || '')}</Text>
            {node.description && (
              <Tooltip title={node.description}>
                <InfoCircleOutlined style={{ color: '#999', fontSize: 11 }} />
              </Tooltip>
            )}
          </div>
          {node.children && node.children.length > 0 && (
            <div style={{ marginLeft: 24, borderLeft: '1px dashed #d9d9d9', paddingLeft: 12 }}>
              {renderTreeNodes(node.children)}
            </div>
          )}
        </div>
      );
    });
  };

  const classTree = buildClassTree(schemaClasses);

  return (
    <div>
      <div style={{ marginBottom: 16 }}>
        <Text style={{ fontSize: 20, fontWeight: 600 }}><DatabaseOutlined /> 本体知识库管理</Text>
      </div>

      {/* 本体实例化版本选择 */}
      <Card size="small" style={{ marginBottom: 16 }}>
        <Space>
          <Text strong>选择本体实例化版本：</Text>
          <Select
            value={selectedOntologyId || undefined}
            onChange={(v) => { setSelectedOntologyId(v); setSparqlResult(null); setInstanceData([]); }}
            style={{ width: 400 }}
            showSearch
            optionFilterProp="label"
            placeholder="选择已完成的实例化版本"
            loading={loading}
            options={ontologies.map(o => ({
              value: o.id,
              label: `${o.name}${o.version ? ` [v${o.version}]` : ''}`,
            }))}
          />
          <Button icon={<ReloadOutlined />} onClick={loadOntologies}>刷新</Button>
          {selectedOntology && (
            <Tag color="blue">{selectedOntology.name}</Tag>
          )}
          {selectedOntology?.version && (
            <Tag color="green">v{selectedOntology.version}</Tag>
          )}
        </Space>
      </Card>

      {!selectedOntologyId ? (
        <Empty description="请先选择一个本体实例化版本" />
      ) : (
        <Tabs
          defaultActiveKey="metadata"
          type="card"
          items={[
            {
              key: 'metadata',
              label: <span><InfoCircleOutlined /> 本体知识库概览</span>,
              children: (
                <div>
                  {metadataLoading ? (
                    <div style={{ textAlign: 'center', padding: 60 }}><Spin size="large" tip="加载中..." /></div>
                  ) : (
                    <>
                      <Row gutter={16} style={{ marginBottom: 24 }}>
                        <Col span={4}>
                          <Card size="small">
                            <Statistic title="三元组总数" value={tripleCount ?? '-'} prefix={<DatabaseOutlined />} />
                          </Card>
                        </Col>
                        <Col span={4}>
                          <Card size="small">
                            <Statistic title="实例总数" value={instanceCount ?? '-'} prefix={<TableOutlined />} />
                          </Card>
                        </Col>
                        <Col span={4}>
                          <Card size="small">
                            <Statistic title="有实例的类" value={classStats.length || '-'} prefix={<ApartmentOutlined />} />
                          </Card>
                        </Col>
                        <Col span={3}>
                          <Card size="small">
                            <Statistic title="对象属性" value={schemaProperties.length} prefix={<ExpandOutlined />} />
                          </Card>
                        </Col>
                        <Col span={3}>
                          <Card size="small">
                            <Statistic title="数据属性" value={dataProperties.length} prefix={<TableOutlined />} />
                          </Card>
                        </Col>
                        <Col span={3}>
                          <Card size="small">
                            <Statistic title="SWRL规则" value={swrlStats.tdb2SwrlCount} prefix={<SafetyCertificateOutlined />} valueStyle={{ color: '#722ed1' }} />
                          </Card>
                        </Col>
                        <Col span={3}>
                          <Card size="small">
                            <Statistic title="业务规则(DB)" value={rulesData.length} prefix={<SafetyCertificateOutlined />} valueStyle={{ color: '#1677ff' }} />
                          </Card>
                        </Col>
                      </Row>

                      <Card
                        title={<span><TableOutlined /> 类实例统计</span>}
                        size="small"
                        extra={<Button size="small" icon={<ReloadOutlined />} onClick={loadMetadata}>刷新</Button>}
                      >
                        <Table
                          size="small"
                          bordered
                          dataSource={classStats.map((r: any, i: number) => ({
                            key: i,
                            className: shortenUri(r.type),
                            count: Number(r.count),
                            iri: r.type,
                          }))}
                          columns={[
                            {
                              title: '序号', width: 60,
                              render: (_: any, __: any, idx: number) => idx + 1,
                            },
                            {
                              title: '类名称', dataIndex: 'className', key: 'className',
                              render: (v: string) => <Text strong>{v}</Text>,
                            },
                            {
                              title: '实例数量', dataIndex: 'count', key: 'count',
                              width: 120,
                              sorter: (a: any, b: any) => a.count - b.count,
                              render: (v: number) => <Badge count={v} style={{ backgroundColor: '#1677ff' }} />,
                            },
                            {
                              title: '类 IRI', dataIndex: 'iri', key: 'iri',
                              ellipsis: true,
                              render: (v: string) => <Tooltip title={v}><Text type="secondary" style={{ fontSize: 11 }}>{shortenUri(v)}</Text></Tooltip>,
                            },
                          ]}
                          pagination={{ pageSize: 20, size: 'small', showTotal: (t) => `共 ${t} 条`, showSizeChanger: true, pageSizeOptions: ['10', '20', '50', '100'] }}
                        />
                      </Card>

                      {/* SWRL 规则概览 */}
                      <Card
                        title={<span><SafetyCertificateOutlined /> SWRL 规则概览</span>}
                        size="small"
                        style={{ marginTop: 16 }}
                        extra={<Button size="small" icon={<ReloadOutlined />} onClick={loadRulesData} loading={rulesLoading}>刷新</Button>}
                      >
                        <Row gutter={16} align="middle" style={{ marginBottom: 16 }}>
                          {/* 左侧：DB 规则 */}
                          <Col span={9}>
                            <Card
                              size="small"
                              hoverable
                              style={{
                                textAlign: 'center', background: swrlActiveCard === 'db' ? '#bae7ff' : '#e6f7ff',
                                borderColor: swrlActiveCard === 'db' ? '#1677ff' : '#91d5ff',
                                cursor: 'pointer',
                              }}
                              onClick={() => setSwrlActiveCard(swrlActiveCard === 'db' ? null : 'db')}
                            >
                              <Statistic
                                title="DB 中 SWRL 类型规则"
                                value={swrlStats.dbSwrlCount}
                                prefix={<DatabaseOutlined />}
                                valueStyle={{ color: '#1677ff' }}
                              />
                              <Text type="secondary" style={{ fontSize: 11 }}>点击查看详情</Text>
                            </Card>
                          </Col>
                          {/* 中间：流转箭头 */}
                          <Col span={6} style={{ textAlign: 'center' }}>
                            <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 4 }}>
                              <Text type="secondary" style={{ fontSize: 11 }}>TTL导出 → 实例化加载</Text>
                              <ArrowRightOutlined style={{ fontSize: 28, color: '#8c8c8c' }} />
                            </div>
                          </Col>
                          {/* 右侧：TDB2 规则 */}
                          <Col span={9}>
                            <Card
                              size="small"
                              hoverable
                              style={{
                                textAlign: 'center', background: swrlActiveCard === 'tdb2' ? '#efdbff' : '#f9f0ff',
                                borderColor: swrlActiveCard === 'tdb2' ? '#722ed1' : '#d3adf7',
                                cursor: 'pointer',
                              }}
                              onClick={() => setSwrlActiveCard(swrlActiveCard === 'tdb2' ? null : 'tdb2')}
                            >
                              <Statistic
                                title="TDB2 中 SWRL 规则"
                                value={swrlStats.tdb2SwrlCount}
                                prefix={<SafetyCertificateOutlined />}
                                valueStyle={{ color: '#722ed1' }}
                              />
                              <Text type="secondary" style={{ fontSize: 11 }}>点击查看详情</Text>
                            </Card>
                          </Col>
                        </Row>

                        {/* 点击卡片后展示的详情列表 */}
                        {swrlActiveCard === 'tdb2' && (
                          <Card size="small" title="TDB2 中的 SWRL 规则列表" style={{ marginBottom: 12 }}>
                            {swrlSparqlRules.length > 0 ? (
                              <Table
                                size="small" bordered
                                dataSource={swrlSparqlRules.map((r: any, i: number) => {
                                  const classNames = r.classNames ? r.classNames.split(' | ') : [];
                                  const classIris = r.classIris ? r.classIris.split(' | ') : [];
                                  // 解析表达式：支持 ClassAtom / DataProp / ObjProp / Builtin 类型
                                  const formatAtomExpr = (expr: string) => {
                                    if (!expr) return '';
                                    const separator = expr.includes(' ∧ ') ? ' ∧ ' : ', ';
                                    return expr.split(/ ∧ |, /).map((atom: string) => {
                                      if (atom.startsWith('data:')) {
                                        // data:http://.../prop(http://.../arg1, arg2) → propName(arg1, arg2)
                                        const inner = atom.replace('data:', '');
                                        const parenIdx = inner.indexOf('(');
                                        if (parenIdx > 0) {
                                          const propUri = inner.substring(0, parenIdx);
                                          const args = inner.substring(parenIdx);
                                          return shortenUri(propUri) + args + '(data)';
                                        }
                                        return inner.split('/').pop() + '(data)';
                                      }
                                      if (atom.startsWith('obj:')) {
                                        const inner = atom.replace('obj:', '');
                                        const parenIdx = inner.indexOf('(');
                                        if (parenIdx > 0) {
                                          const propUri = inner.substring(0, parenIdx);
                                          const args = inner.substring(parenIdx);
                                          return shortenUri(propUri) + args + '(obj)';
                                        }
                                        return inner.split('/').pop() + '(obj)';
                                      }
                                      if (atom.startsWith('builtin:')) {
                                        const inner = atom.replace('builtin:', '');
                                        const parenIdx = inner.indexOf('(');
                                        if (parenIdx > 0) {
                                          const builtinUri = inner.substring(0, parenIdx);
                                          const args = inner.substring(parenIdx);
                                          return shortenUri(builtinUri) + args;
                                        }
                                        return inner.split('/').pop() + '()';
                                      }
                                      return shortenUri(atom);
                                    }).join(separator);
                                  };
                                  const bodyExpr = formatAtomExpr(r.bodyExpr || '');
                                  const headExpr = formatAtomExpr(r.headExpr || '');
                                  const swrlExpr = bodyExpr && headExpr ? `${bodyExpr} → ${headExpr}` : (bodyExpr || headExpr || '');
                                  return { key: i, rule: r.rule || '', label: r.label || '', swrlExpr, classNames, classIris };
                                })}
                                columns={[
                                  { title: '序号', width: 60, render: (_: any, __: any, idx: number) => idx + 1 },
                                  { title: '规则名称', dataIndex: 'label', width: 180,
                                    render: (v: string, record: any) => {
                                      const ruleIri = record.rule || '';
                                      const display = v || ruleIri.split('#').pop() || ruleIri.split('/').pop() || '(未命名)';
                                      return <Text strong>{display}</Text>;
                                    },
                                  },
                                  { title: 'SWRL 表达式', dataIndex: 'swrlExpr', ellipsis: true,
                                    render: (v: string) => v ? <Tooltip title={v}><Text style={{ fontSize: 12 }}>{v}</Text></Tooltip> : <Text type="secondary">-</Text>,
                                  },
                                  { title: '涉及的类', dataIndex: 'classNames', width: 180,
                                    render: (v: string[]) => v && v.length > 0 ? v.map((c: string, i: number) => <Tag key={i} color="blue">{c}</Tag>) : <Text type="secondary">-</Text>,
                                  },
                                  { title: '类 IRI', dataIndex: 'classIris',
                                    render: (v: string[]) => v && v.length > 0 ? v.map((iri: string, i: number) => <Tooltip key={i} title={iri}><Tag><Text copyable style={{ fontSize: 11 }}>{shortenUri(iri)}</Text></Tag></Tooltip>) : <Text type="secondary">-</Text>,
                                  },
                                ]}
                                pagination={{ pageSize: 10, size: 'small', showTotal: (t) => `共 ${t} 条` }}
                              />
                            ) : <Empty description="暂无 TDB2 中的 SWRL 规则" image={Empty.PRESENTED_IMAGE_SIMPLE} />}
                          </Card>
                        )}

                        {swrlActiveCard === 'db' && (
                          <Card size="small" title="DB 中的 SWRL 类型规则列表" style={{ marginBottom: 12 }}>
                            {(() => {
                              const swrlDbRules = (rulesData || []).filter((r: any) => r.type === 'SWRL' || r.swrlRule);
                              return swrlDbRules.length > 0 ? (
                                <Table
                                  size="small" bordered
                                  dataSource={swrlDbRules.map((r: any, i: number) => {
                                    let classNames: string[] = [];
                                    let classIris: string[] = [];
                                    // 构建 IRI -> label 映射（从 schemaClasses 获取中文名称）
                                    const classLabelMap: Record<string, string> = {};
                                    (schemaClasses || []).forEach((cls: any) => {
                                      if (cls.iri && cls.label) classLabelMap[cls.iri] = cls.label;
                                    });
                                    try {
                                      const parsed = typeof r.involvedClasses === 'string' ? JSON.parse(r.involvedClasses) : (Array.isArray(r.involvedClasses) ? r.involvedClasses : []);
                                      classNames = parsed.map((iri: string) => classLabelMap[iri] || shortenUri(iri));
                                      classIris = parsed;
                                    } catch { /* ignore parse error */ }
                                    return { key: i, name: r.name || '', swrlRule: r.swrlRule || '', classNames, classIris };
                                  })}
                                  columns={[
                                    { title: '序号', width: 60, render: (_: any, __: any, idx: number) => idx + 1 },
                                    { title: '规则名称', dataIndex: 'name', width: 180, render: (v: string) => <Text strong>{v || '(未命名)'}</Text> },
                                    { title: 'SWRL 表达式', dataIndex: 'swrlRule', ellipsis: true,
                                      render: (v: string) => v ? <Tooltip title={v}><Text style={{ fontSize: 12 }}>{v}</Text></Tooltip> : <Text type="secondary">-</Text>,
                                    },
                                    { title: '涉及的类', dataIndex: 'classNames', width: 180,
                                      render: (v: string[]) => v && v.length > 0 ? v.map((c: string, i: number) => <Tag key={i} color="blue">{c}</Tag>) : <Text type="secondary">-</Text>,
                                    },
                                    { title: '类 IRI', dataIndex: 'classIris',
                                      render: (v: string[]) => v && v.length > 0 ? v.map((iri: string, i: number) => <Tooltip key={i} title={iri}><Tag><Text copyable style={{ fontSize: 11 }}>{shortenUri(iri)}</Text></Tag></Tooltip>) : <Text type="secondary">-</Text>,
                                    },
                                  ]}
                                  pagination={{ pageSize: 10, size: 'small', showTotal: (t) => `共 ${t} 条` }}
                                />
                              ) : <Empty description="暂无 DB 中的 SWRL 类型规则" image={Empty.PRESENTED_IMAGE_SIMPLE} />;
                            })()}
                          </Card>
                        )}
                      </Card>
                    </>
                  )}
                </div>
              ),
            },
            {
              key: 'schema',
              label: <span><ApartmentOutlined /> Schema 浏览</span>,
              children: (
                <div>
                  {schemaLoading ? (
                    <div style={{ textAlign: 'center', padding: 60 }}><Spin size="large" tip="加载中..." /></div>
                  ) : schemaClasses.length === 0 ? (
                    <Empty description="未找到 Schema 数据" />
                  ) : (
                    <>
                      <Space style={{ marginBottom: 16 }}>
                        <Text strong>视图模式：</Text>
                        <Select
                          value={viewMode}
                          onChange={setViewMode}
                          style={{ width: 120 }}
                          options={[
                            { value: 'tree', label: '树形结构' },
                            { value: 'graph', label: '图形可视化' },
                          ]}
                        />
                        <Divider type="vertical" />
                        <Tag color="blue">{schemaClasses.length} 个类</Tag>
                        <Tag color="purple">{schemaProperties.length} 个属性</Tag>
                        <Button size="small" icon={<ReloadOutlined />} onClick={loadSchemaData}>刷新</Button>
                      </Space>

                      {viewMode === 'tree' ? (
                        <>
                          <div style={{ display: 'flex', gap: 24 }}>
                            {/* 类层次结构（左侧） */}
                            <Card
                              title={<span><ApartmentOutlined /> 类层次结构 <Text type="secondary" style={{ fontSize: 12, fontWeight: 'normal' }}>（点击类名可查看其实例数据）</Text></span>}
                              size="small"
                              style={{ flex: 1, minHeight: 400, maxHeight: 600, overflow: 'auto' }}
                            >
                              {classTree.length > 0 ? (
                                renderTreeNodes(classTree)
                              ) : (
                                schemaClasses.map((cls: any, i: number) => {
                                  // 验证 IRI 是否有效
                                  const validIri = cls.iri && (cls.iri.startsWith('http://') || cls.iri.startsWith('https://')) ? cls.iri : null;
                                  // 尝试从 classStats 中查找匹配的 IRI
                                  const matchedStat = !validIri ? classStats.find((s: any) => {
                                    const statIri = s.type;
                                    const statShortName = shortenUri(statIri);
                                    return statShortName === cls.label || statShortName === shortenUri(cls.iri || '');
                                  }) : null;
                                  const actualIri = validIri || matchedStat?.type;

                                  return (
                                  <div key={cls.iri || i} style={{ marginBottom: 4 }}>
                                    <div
                                      style={{
                                        padding: '6px 12px', borderRadius: 6,
                                        background: actualIri ? '#fafafa' : '#f5f5f5',
                                        border: '1px solid #e8e8e8',
                                        cursor: actualIri ? 'pointer' : 'not-allowed',
                                        display: 'inline-flex', alignItems: 'center', gap: 6,
                                        opacity: actualIri ? 1 : 0.6,
                                      }}
                                      onClick={() => {
                                        if (actualIri) {
                                          loadInstancesForClass(actualIri);
                                        } else {
                                          message.warning(`类 "${cls.label}" 缺少有效的 IRI，无法查询实例数据`);
                                        }
                                      }}
                                    >
                                      <div style={{
                                        width: 10, height: 10, borderRadius: '50%',
                                        background: NODE_COLORS[i % NODE_COLORS.length],
                                      }} />
                                      <Text strong style={{ fontSize: 13 }}>{cls.label || shortenUri(cls.iri || '')}</Text>
                                      {cls.description && (
                                        <Tooltip title={cls.description}>
                                          <InfoCircleOutlined style={{ color: '#999', fontSize: 11 }} />
                                        </Tooltip>
                                      )}
                                    </div>
                                  </div>
                                );})
                              )}
                            </Card>

                            {/* 实例数据（右侧） */}
                            {selectedClass ? (
                              <Card
                                title={<span><TableOutlined /> 实例数据 - {shortenUri(selectedClass)}</span>}
                                size="small"
                                style={{ flex: 1, minHeight: 400 }}
                                extra={
                                  <Button size="small" onClick={() => { setSelectedClass(''); setInstanceData([]); setInstanceColumns([]); }}>
                                    关闭
                                  </Button>
                                }
                              >
                                {instanceLoading ? (
                                  <div style={{ textAlign: 'center', padding: 40 }}><Spin /></div>
                                ) : instanceData.length > 0 ? (
                                  <Table
                                    size="small"
                                    bordered
                                    dataSource={instanceData}
                                    columns={instanceColumns}
                                    pagination={{ pageSize: 10, size: 'small', showTotal: (t) => `共 ${t} 条`, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'] }}
                                    scroll={{ x: 'max-content', y: 400 }}
                                  />
                                ) : (
                                  <Empty description="该类暂无实例数据" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                                )}
                              </Card>
                            ) : (
                              <Card
                                title={<span><TableOutlined /> 实例数据</span>}
                                size="small"
                                style={{ flex: 1, minHeight: 400 }}
                              >
                                <Empty description="点击左侧类名可查看实例数据" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                              </Card>
                            )}
                          </div>

                          {/* 对象属性（下方） */}
                          <Card
                            title={<span><ExpandOutlined /> 对象属性</span>}
                            size="small"
                            style={{ marginTop: 16 }}
                          >
                            {schemaProperties.length > 0 ? (
                              <Table
                                size="small"
                                bordered
                                dataSource={schemaProperties.map((p: any, i: number) => ({
                                  key: p.id || i,
                                  name: p.label || shortenUri(p.iri || ''),
                                  iri: p.iri,
                                  source: p.sourceType || p.domain || '',
                                  target: p.targetType || p.range || '',
                                  description: p.description,
                                }))}
                                columns={[
                                  { title: '属性名', dataIndex: 'name', render: (v: string) => <Text strong>{v}</Text> },
                                  { title: '源类', dataIndex: 'source', render: (v: string) => <Tag color="blue">{shortenUri(v)}</Tag> },
                                  { title: '目标类', dataIndex: 'target', render: (v: string) => <Tag color="green">{shortenUri(v)}</Tag> },
                                ]}
                                pagination={{ pageSize: 10, size: 'small', showTotal: (t) => `共 ${t} 条`, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'] }}
                              />
                            ) : (
                              <Empty description="无对象属性" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                            )}
                          </Card>

                          {/* 数据属性 */}
                          <Card
                            title={<span><TableOutlined /> 数据属性</span>}
                            size="small"
                            style={{ marginTop: 16 }}
                            extra={<Button size="small" icon={<ReloadOutlined />} onClick={loadDataProperties} loading={dataPropertiesLoading}>刷新</Button>}
                          >
                            {dataProperties.length > 0 ? (
                              <Table
                                size="small"
                                bordered
                                dataSource={dataProperties.map((p: any, i: number) => ({
                                  key: i,
                                  name: shortenUri(p.prop || ''),
                                  iri: p.prop || '',
                                  label: p.label || '',
                                }))}
                                columns={[
                                  { title: '属性名', dataIndex: 'name', render: (v: string) => <Text strong>{v}</Text> },
                                  { title: '标签', dataIndex: 'label', render: (v: string) => v ? <Tag color="cyan">{v}</Tag> : <Text type="secondary">-</Text> },
                                  { title: 'IRI', dataIndex: 'iri', ellipsis: true, render: (v: string) => <Tooltip title={v}><Text style={{ fontSize: 11 }} copyable>{v}</Text></Tooltip> },
                                ]}
                                pagination={{ pageSize: 10, size: 'small', showTotal: (t) => `共 ${t} 条`, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'] }}
                              />
                            ) : (
                              <Empty description="无数据属性" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                            )}
                          </Card>

                          {/* SWRL 规则 */}
                          <Card
                            title={<span><SafetyCertificateOutlined /> SWRL 规则</span>}
                            size="small"
                            style={{ marginTop: 16 }}
                            extra={<Button size="small" icon={<ReloadOutlined />} onClick={loadRulesData} loading={rulesLoading}>刷新</Button>}
                          >
                            {swrlSparqlRules.length > 0 ? (
                              <Table
                                size="small"
                                bordered
                                dataSource={swrlSparqlRules.map((r: any, i: number) => ({
                                  key: i,
                                  rule: r.rule || '',
                                  label: r.label || '',
                                }))}
                                columns={[
                                  { title: '序号', width: 60, render: (_: any, __: any, idx: number) => idx + 1 },
                                  { title: '规则名称', dataIndex: 'label', width: 200,
                                    render: (v: string, record: any) => {
                                      const ruleIri = record.rule || '';
                                      const display = v || ruleIri.split('#').pop() || ruleIri.split('/').pop() || '(未命名)';
                                      return <Text strong>{display}</Text>;
                                    },
                                  },
                                  { title: '规则 IRI', dataIndex: 'rule',
                                    render: (v: string) => <Tooltip title={v}><Text copyable style={{ fontSize: 12 }}>{shortenUri(v)}</Text></Tooltip>,
                                  },
                                ]}
                                pagination={{ pageSize: 10, size: 'small' }}
                              />
                            ) : (
                              <Empty description="暂无 SWRL 规则 (swrl:Imp)" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                            )}
                          </Card>
                        </>
                      ) : (
                        <Card
                          title={<span>Schema 图形可视化</span>}
                          size="small"
                          style={{ height: 600 }}
                          styles={{ body: { height: 'calc(100% - 57px)' } }}
                        >
                          <div ref={graphContainerRef} style={{ width: '100%', height: '100%' }} />
                        </Card>
                      )}

                      {/* 图形模式下的实例数据详情 */}
                      {viewMode === 'graph' && selectedClass && (
                        <Card
                          title={<span><TableOutlined /> 实例数据 - {shortenUri(selectedClass)}</span>}
                          size="small"
                          style={{ marginTop: 16 }}
                          extra={
                            <Button size="small" onClick={() => { setSelectedClass(''); setInstanceData([]); setInstanceColumns([]); }}>
                              关闭
                            </Button>
                          }
                        >
                          {instanceLoading ? (
                            <div style={{ textAlign: 'center', padding: 40 }}><Spin /></div>
                          ) : instanceData.length > 0 ? (
                            <Table
                              size="small"
                              bordered
                              dataSource={instanceData}
                              columns={instanceColumns}
                              pagination={{ pageSize: 20, size: 'small', showTotal: (t) => `共 ${t} 条`, showSizeChanger: true, pageSizeOptions: ['10', '20', '50', '100'] }}
                              scroll={{ x: 'max-content', y: 400 }}
                            />
                          ) : (
                            <Empty description="该类暂无实例数据" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                          )}
                        </Card>
                      )}
                    </>
                  )}
                </div>
              ),
            },
            {
              key: 'sparql',
              label: <span><CodeOutlined /> SPARQL 查询</span>,
              children: (
                <div>
                  <Alert
                    type="info"
                    showIcon
                    message="交互式 SPARQL 查询面板 - 可直接查询 Jena TDB2 中的本体数据"
                    style={{ marginBottom: 12 }}
                  />

                  <Space wrap style={{ marginBottom: 12 }}>
                    <Text type="secondary" style={{ fontSize: 12 }}>快速查询模板：</Text>
                    {SPARQL_TEMPLATES.map(t => (
                      <Tag
                        key={t.label}
                        color="blue"
                        style={{ cursor: 'pointer' }}
                        onClick={() => setSparqlQuery(t.query)}
                      >
                        {t.label}
                      </Tag>
                    ))}
                  </Space>

                  <TextArea
                    value={sparqlQuery}
                    onChange={e => setSparqlQuery(e.target.value)}
                    placeholder="输入 SPARQL 查询语句..."
                    style={{
                      fontFamily: 'Consolas, Monaco, "Courier New", monospace',
                      fontSize: 13,
                      marginBottom: 12,
                    }}
                    autoSize={{ minRows: 8, maxRows: 16 }}
                  />

                  <Space style={{ marginBottom: 16 }}>
                    <Button
                      type="primary"
                      icon={<SearchOutlined />}
                      loading={sparqlLoading}
                      onClick={handleRunSparql}
                    >
                      执行查询
                    </Button>
                    <Button
                      icon={<CopyOutlined />}
                      onClick={() => {
                        navigator.clipboard.writeText(sparqlQuery);
                        message.success('已复制');
                      }}
                    >
                      复制查询
                    </Button>
                    <Button onClick={() => { setSparqlQuery(''); setSparqlResult(null); }}>清空</Button>
                  </Space>

                  {sparqlLoading && (
                    <div style={{ textAlign: 'center', padding: 40 }}><Spin tip="查询中..." /></div>
                  )}

                  {sparqlResult && !sparqlLoading && (
                    <div>
                      {sparqlResult.error ? (
                        <Alert type="error" showIcon message="查询失败" description={sparqlResult.message || sparqlResult.error} />
                      ) : sparqlResult.variables && sparqlResult.variables.length > 0 ? (
                        <>
                          <Space style={{ marginBottom: 8 }}>
                            <Text type="secondary" style={{ fontSize: 12 }}>
                              返回 {sparqlResult.bindings?.length || 0} 条结果，{sparqlResult.variables.length} 个变量
                            </Text>
                          </Space>
                          <Table
                            size="small"
                            bordered
                            dataSource={(sparqlResult.bindings || []).map((row: any, idx: number) => {
                              const processed: any = { _key: idx };
                              sparqlResult.variables.forEach((v: string) => {
                                processed[v] = row[v] || '';
                              });
                              return processed;
                            })}
                            columns={sparqlResult.variables.map((v: string) => {
                              // 对 classType 列做特殊渲染，标记超类/继承类/中间类/独立类
                              if (v === 'classType') {
                                return {
                                  title: '类类型',
                                  dataIndex: v,
                                  key: v,
                                  width: 120,
                                  render: (val: string) => {
                                    const typeMap: Record<string, { color: string; label: string }> = {
                                      '超类': { color: 'gold', label: '超类 (Top Class)' },
                                      '中间类': { color: 'blue', label: '中间类 (Middle)' },
                                      '继承类': { color: 'green', label: '继承类 (Sub)' },
                                      '独立类': { color: 'default', label: '独立类 (Standalone)' },
                                    };
                                    const info = typeMap[val] || { color: 'default', label: val };
                                    return <Tag color={info.color}>{info.label}</Tag>;
                                  },
                                };
                              }
                              // 对 parentClass 列显示短名称
                              if (v === 'parentClass') {
                                return {
                                  title: '父类',
                                  dataIndex: v,
                                  key: v,
                                  ellipsis: true,
                                  width: 220,
                                  render: (val: string) => val ? (
                                    <Tooltip title={val}><Tag color="orange">{shortenUri(val)}</Tag></Tooltip>
                                  ) : <Text type="secondary">-</Text>,
                                };
                              }
                              // 对 class 列显示可复制的短名称
                              if (v === 'class') {
                                return {
                                  title: '类 IRI',
                                  dataIndex: v,
                                  key: v,
                                  ellipsis: true,
                                  width: 280,
                                  render: (val: string) => (
                                    <Tooltip title={val}>
                                      <Text copyable style={{ fontSize: 12, wordBreak: 'break-all' }}>{shortenUri(val)}</Text>
                                    </Tooltip>
                                  ),
                                };
                              }
                              return {
                                title: v,
                                dataIndex: v,
                                key: v,
                                ellipsis: true,
                                width: 220,
                                render: (val: string) => (
                                  <Tooltip title={val}>
                                    <Text style={{ fontSize: 12, wordBreak: 'break-all' }}>{shortenUri(val || '')}</Text>
                                  </Tooltip>
                                ),
                              };
                            })}
                            rowKey="_key"
                            scroll={{ x: 'max-content' }}
                            pagination={{ pageSize: 50, size: 'small', showTotal: (t) => `共 ${t} 条`, showSizeChanger: true, pageSizeOptions: ['20', '50', '100', '200'] }}
                          />
                        </>
                      ) : (
                        <Empty description="查询无结果" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                      )}
                    </div>
                  )}
                </div>
              ),
            },
            {
              key: 'rules',
              label: <span><SafetyCertificateOutlined /> 规则浏览</span>,
              children: (
                <div>
                  <Space style={{ marginBottom: 16 }}>
                    <Button icon={<ReloadOutlined />} onClick={loadRulesData} loading={rulesLoading}>刷新规则</Button>
                    <Button icon={<SafetyCertificateOutlined />} onClick={loadSwrlDetails} loading={swrlDetailLoading}>加载 SWRL 详情</Button>
                    <Tag color="blue">{rulesData.length} 条业务规则</Tag>
                    <Tag color="purple">{swrlSparqlRules.length} 条 SWRL 规则 (TDB2)</Tag>
                    <Tag color="green">{swrlStats.dbSwrlCount} 条 SWRL 规则 (DB)</Tag>
                  </Space>

                  {rulesLoading ? (
                    <div style={{ textAlign: 'center', padding: 40 }}><Spin tip="加载规则中..." /></div>
                  ) : (
                    <>
                      {/* DB 规则表格 */}
                      <Card
                        title={<span><SafetyCertificateOutlined /> 业务规则列表</span>}
                        size="small"
                        style={{ marginBottom: 16 }}
                      >
                        {rulesData.length > 0 ? (
                          <Table
                            size="small"
                            bordered
                            dataSource={rulesData.map((r: any, i: number) => ({
                              key: r.id || i,
                              name: r.name || '',
                              type: r.type || '',
                              priority: r.priority || '',
                              swrlRule: r.swrlRule || '',
                              involvedClasses: r.involvedClasses || '',
                              involvedDataProperties: r.involvedDataProperties || '',
                              status: r.status || '',
                              condition: r.conditionJson || '',
                              action: r.actionJson || '',
                            }))}
                            columns={[
                              { title: '规则名称', dataIndex: 'name', key: 'name', width: 180,
                                render: (v: string) => <Text strong>{v}</Text>,
                              },
                              { title: '类型', dataIndex: 'type', key: 'type', width: 100,
                                render: (v: string) => {
                                  const colorMap: Record<string, string> = { SWRL: 'purple', CONDITION: 'blue', EVENT: 'green', TEMPORAL: 'orange', COMPOSITE: 'cyan' };
                                  return <Tag color={colorMap[v] || 'default'}>{v}</Tag>;
                                },
                              },
                              { title: '优先级', dataIndex: 'priority', key: 'priority', width: 80,
                                render: (v: string) => {
                                  const colorMap: Record<string, string> = { CRITICAL: 'red', HIGH: 'orange', MEDIUM: 'blue', LOW: 'default' };
                                  return <Tag color={colorMap[v] || 'default'}>{v}</Tag>;
                                },
                              },
                              { title: '状态', dataIndex: 'status', key: 'status', width: 80,
                                render: (v: string) => {
                                  const colorMap: Record<string, string> = { ACTIVE: 'green', DRAFT: 'default', DEPRECATED: 'red' };
                                  return <Tag color={colorMap[v] || 'default'}>{v}</Tag>;
                                },
                              },
                              { title: '涉及的类', dataIndex: 'involvedClasses', key: 'involvedClasses', width: 200,
                                render: (v: string) => {
                                  if (!v) return <Text type="secondary">-</Text>;
                                  try {
                                    const arr = JSON.parse(v);
                                    if (Array.isArray(arr)) return arr.map((c: string) => <Tag key={c} color="blue" style={{ marginBottom: 2 }}>{shortenUri(c)}</Tag>);
                                  } catch { /* ignore */ }
                                  return <Text style={{ fontSize: 11 }}>{v}</Text>;
                                },
                              },
                              { title: '涉及的数据属性', dataIndex: 'involvedDataProperties', key: 'involvedDataProperties', width: 200,
                                render: (v: string) => {
                                  if (!v) return <Text type="secondary">-</Text>;
                                  try {
                                    const arr = JSON.parse(v);
                                    if (Array.isArray(arr)) return arr.map((p: string) => <Tag key={p} color="cyan" style={{ marginBottom: 2 }}>{shortenUri(p)}</Tag>);
                                  } catch { /* ignore */ }
                                  return <Text style={{ fontSize: 11 }}>{v}</Text>;
                                },
                              },
                              { title: 'SWRL 表达式', dataIndex: 'swrlRule', key: 'swrlRule', width: 300,
                                render: (v: string) => v ? (
                                  <Tooltip title={v}>
                                    <Text code style={{ fontSize: 11, wordBreak: 'break-all' }}>{v.length > 60 ? v.substring(0, 60) + '...' : v}</Text>
                                  </Tooltip>
                                ) : <Text type="secondary">-</Text>,
                              },
                              { title: '条件', dataIndex: 'condition', key: 'condition', width: 200,
                                render: (v: string) => v ? (
                                  <Tooltip title={v}>
                                    <Text style={{ fontSize: 11 }}>{v.length > 40 ? v.substring(0, 40) + '...' : v}</Text>
                                  </Tooltip>
                                ) : <Text type="secondary">-</Text>,
                              },
                              { title: '动作', dataIndex: 'action', key: 'action', width: 200,
                                render: (v: string) => v ? (
                                  <Tooltip title={v}>
                                    <Text style={{ fontSize: 11 }}>{v.length > 40 ? v.substring(0, 40) + '...' : v}</Text>
                                  </Tooltip>
                                ) : <Text type="secondary">-</Text>,
                              },
                            ]}
                            pagination={{ pageSize: 10, size: 'small', showTotal: (t) => `共 ${t} 条`, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'] }}
                            scroll={{ x: 'max-content' }}
                            expandable={{
                              expandedRowRender: (record: any) => (
                                <Descriptions size="small" bordered column={1}>
                                  {record.swrlRule && (
                                    <Descriptions.Item label="SWRL 规则表达式">
                                      <Text code style={{ fontSize: 12, whiteSpace: 'pre-wrap' }}>{record.swrlRule}</Text>
                                    </Descriptions.Item>
                                  )}
                                  {record.involvedClasses && (
                                    <Descriptions.Item label="涉及的类">
                                      {(() => {
                                        try {
                                          const arr = JSON.parse(record.involvedClasses);
                                          if (Array.isArray(arr)) return arr.map((c: string) => <Tag key={c} color="blue" style={{ marginBottom: 2 }}>{shortenUri(c)}</Tag>);
                                        } catch { /* ignore */ }
                                        return <Text>{record.involvedClasses}</Text>;
                                      })()}
                                    </Descriptions.Item>
                                  )}
                                  {record.involvedDataProperties && (
                                    <Descriptions.Item label="涉及的数据属性">
                                      {(() => {
                                        try {
                                          const arr = JSON.parse(record.involvedDataProperties);
                                          if (Array.isArray(arr)) return arr.map((p: string) => <Tag key={p} color="cyan" style={{ marginBottom: 2 }}>{shortenUri(p)}</Tag>);
                                        } catch { /* ignore */ }
                                        return <Text>{record.involvedDataProperties}</Text>;
                                      })()}
                                    </Descriptions.Item>
                                  )}
                                  {record.condition && (
                                    <Descriptions.Item label="条件 JSON">
                                      <Text style={{ fontSize: 12, whiteSpace: 'pre-wrap' }}>{record.condition}</Text>
                                    </Descriptions.Item>
                                  )}
                                  {record.action && (
                                    <Descriptions.Item label="动作 JSON">
                                      <Text style={{ fontSize: 12, whiteSpace: 'pre-wrap' }}>{record.action}</Text>
                                    </Descriptions.Item>
                                  )}
                                </Descriptions>
                              ),
                            }}
                          />
                        ) : (
                          <Empty description="暂无业务规则" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                        )}
                      </Card>

                      {/* TDB2 中的 SWRL 规则 */}
                      <Card
                        title={<span><CodeOutlined /> TDB2 中的 SWRL 规则 (SPARQL 查询)</span>}
                        size="small"
                        style={{ marginBottom: 16 }}
                      >
                        {swrlSparqlRules.length > 0 ? (
                          <Table
                            size="small"
                            bordered
                            dataSource={swrlSparqlRules.map((r: any, i: number) => ({
                              key: i,
                              rule: r.rule || '',
                              label: r.label || '',
                            }))}
                            columns={[
                              { title: '序号', width: 60, render: (_: any, __: any, idx: number) => idx + 1 },
                              { title: '规则名称', dataIndex: 'label', key: 'label', width: 200,
                                render: (v: string) => v ? <Text strong>{v}</Text> : <Text type="secondary">(无标签)</Text>,
                              },
                              { title: '规则 IRI', dataIndex: 'rule', key: 'rule',
                                render: (v: string) => <Tooltip title={v}><Text copyable style={{ fontSize: 12 }}>{shortenUri(v)}</Text></Tooltip>,
                              },
                            ]}
                            pagination={{ pageSize: 10, size: 'small' }}
                          />
                        ) : (
                          <Empty description="TDB2 中暂无 SWRL 规则声明 (swrl:Imp)" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                        )}
                      </Card>

                      {/* SWRL 规则详情（含 body/head 原子分解） */}
                      <Card
                        title={<span><SafetyCertificateOutlined /> SWRL 规则详情（规则体/头分解）</span>}
                        size="small"
                        extra={<Button size="small" icon={<ReloadOutlined />} onClick={loadSwrlDetails} loading={swrlDetailLoading}>加载详情</Button>}
                      >
                        <Alert
                          type="info"
                          showIcon
                          message="点击「加载详情」按钮可获取 SWRL 规则的 body（条件）和 head（结论）原子分解信息"
                          style={{ marginBottom: 12 }}
                        />
                        {swrlDetailRules.length > 0 ? (
                          <Table
                            size="small"
                            bordered
                            dataSource={swrlDetailRules.map((r: any, i: number) => ({
                              key: i,
                              rule: r.rule || '',
                              label: r.label || '',
                              bodyAtoms: r.bodyAtoms || '',
                              headAtoms: r.headAtoms || '',
                            }))}
                            columns={[
                              { title: '序号', width: 60, render: (_: any, __: any, idx: number) => idx + 1 },
                              { title: '规则名称', dataIndex: 'label', width: 180,
                                render: (v: string) => v ? <Text strong>{v}</Text> : <Text type="secondary">(无标签)</Text>,
                              },
                              { title: '规则 IRI', dataIndex: 'rule', width: 250,
                                render: (v: string) => <Tooltip title={v}><Text copyable style={{ fontSize: 12 }}>{shortenUri(v)}</Text></Tooltip>,
                              },
                              { title: 'Body（条件原子）', dataIndex: 'bodyAtoms', width: 300,
                                render: (v: string) => v ? (
                                  <div>
                                    {v.split(' | ').map((atom: string, idx: number) => (
                                      <Tag key={idx} color="orange" style={{ marginBottom: 2 }}>{shortenUri(atom)}</Tag>
                                    ))}
                                  </div>
                                ) : <Text type="secondary">-</Text>,
                              },
                              { title: 'Head（结论原子）', dataIndex: 'headAtoms', width: 300,
                                render: (v: string) => v ? (
                                  <div>
                                    {v.split(' | ').map((atom: string, idx: number) => (
                                      <Tag key={idx} color="green" style={{ marginBottom: 2 }}>{shortenUri(atom)}</Tag>
                                    ))}
                                  </div>
                                ) : <Text type="secondary">-</Text>,
                              },
                            ]}
                            pagination={{ pageSize: 10, size: 'small', showTotal: (t) => `共 ${t} 条` }}
                            scroll={{ x: 'max-content' }}
                          />
                        ) : (
                          <Empty description="请点击「加载详情」按钮获取 SWRL 规则分解信息" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                        )}
                      </Card>
                    </>
                  )}
                </div>
              ),
            },
            {
              key: 'instances',
              label: <span><TableOutlined /> 实例数据浏览</span>,
              children: (
                <div>
                  {/* 按类统计实例数量 */}
                  <Card
                    title={<span><ApartmentOutlined /> 按类统计实例数量</span>}
                    size="small"
                    extra={<Button size="small" icon={<ReloadOutlined />} onClick={loadMetadata}>刷新</Button>}
                    style={{ marginBottom: 16 }}
                  >
                    {classStats.length > 0 ? (
                      <Table
                        size="small"
                        bordered
                        dataSource={classStats.map((r: any, i: number) => ({
                          key: i,
                          className: shortenUri(r.type),
                          count: Number(r.count),
                          iri: r.type,
                        }))}
                        columns={[
                          {
                            title: '序号', width: 60,
                            render: (_: any, __: any, idx: number) => idx + 1,
                          },
                          {
                            title: '类名称', dataIndex: 'className', key: 'className',
                            render: (v: string) => <Text strong>{v}</Text>,
                          },
                          {
                            title: '实例数量', dataIndex: 'count', key: 'count',
                            width: 120, sorter: (a: any, b: any) => a.count - b.count,
                            render: (v: number) => <Badge count={v} style={{ backgroundColor: '#1677ff' }} />,
                          },
                          {
                            title: '类 IRI', dataIndex: 'iri',
                            ellipsis: true,
                            render: (v: string) => <Tooltip title={v}><Text type="secondary" style={{ fontSize: 11 }}>{shortenUri(v)}</Text></Tooltip>,
                          },
                        ]}
                        pagination={{ pageSize: 10, size: 'small', showTotal: (t) => `共 ${t} 个类`, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'] }}
                        onRow={(record) => ({
                          style: { cursor: 'pointer' },
                          onClick: () => loadInstancesForClass(record.iri),
                        })}
                        rowClassName={(record) => record.iri === selectedClass ? 'ant-table-row-selected' : ''}
                      />
                    ) : (
                      <Empty description="暂无实例统计数据" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                    )}
                  </Card>

                  {/* 选中类的详细实例数据 */}
                  {selectedClass ? (
                    <Card
                      title={<span><TableOutlined /> 实例详情 - {shortenUri(selectedClass)}</span>}
                      size="small"
                      extra={
                        <Button size="small" onClick={() => { setSelectedClass(''); setInstanceData([]); setInstanceColumns([]); }}>
                          关闭
                        </Button>
                      }
                    >
                      {instanceLoading ? (
                        <div style={{ textAlign: 'center', padding: 40 }}><Spin /></div>
                      ) : instanceData.length > 0 ? (
                        <Table
                          size="small"
                          bordered
                          dataSource={instanceData}
                          columns={instanceColumns}
                          pagination={{ pageSize: 20, size: 'small', showTotal: (t) => `共 ${t} 条`, showSizeChanger: true, pageSizeOptions: ['10', '20', '50', '100'] }}
                          scroll={{ x: 'max-content', y: 500 }}
                          title={() => (
                            <Space>
                              <Text strong>{shortenUri(selectedClass)}</Text>
                              <Tag color="blue">{instanceData.length} 条实例</Tag>
                            </Space>
                          )}
                        />
                      ) : (
                        <Empty description="该类暂无实例数据" image={Empty.PRESENTED_IMAGE_SIMPLE} />
                      )}
                    </Card>
                  ) : null}
                </div>
              ),
            },
          ]}
        />
      )}
    </div>
  );
}
