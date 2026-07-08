package com.ontomind.ontology.service.reasoning;

import com.ontomind.common.exception.BusinessException;
import com.ontomind.common.util.TtlSyntaxFixer;
import com.ontomind.ontology.model.Ontology;
import com.ontomind.ontology.model.ObjectType;
import com.ontomind.ontology.model.LinkType;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.jena.query.*;
import org.apache.jena.rdf.model.*;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.tdb2.TDB2Factory;
import org.apache.jena.fuseki.main.FusekiServer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.reasoner.*;
import org.semanticweb.owlapi.util.ShortFormProvider;
import org.semanticweb.owlapi.util.SimpleShortFormProvider;

import openllet.owlapi.PelletReasonerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 混合推理服务
 * - HermiT: OWL 2 DL 完整一致性检查（与 Protégé 一致）
 * - Jena TDB2: TTL 持久化存储 + SPARQL 查询
 */
@Slf4j
@Service
public class ReasoningService {

    // HermiT ReasonerFactory 候选类名（不同版本的包名可能不同）
    private static final String[] HERMIT_FACTORY_CANDIDATES = {
            "org.semanticweb.HermiT.ReasonerFactory",
            "org.semanticweb.HermiT.ProtegeReasonerFactory",
            "org.semanticweb.hermits.ReasonerFactory",
            "org.hermine.hermits.ReasonerFactory"
    };

    @Value("${jena.tdb2.storage-path:./storage/tdb2}")
    private String tdb2StoragePath;

    @Value("${fuseki.embedded.enabled:true}")
    private boolean fusekiEmbeddedEnabled;

    @Value("${fuseki.embedded.port:3030}")
    private int fusekiEmbeddedPort;

    @Value("${fuseki.dataset:ontomind}")
    private String fusekiDatasetName;

    /** TDB2 持久化 Dataset */
    private Dataset tdb2Dataset;

    /** 内嵌 Fuseki Server 实例 */
    private FusekiServer fusekiServer;

    /**
     * Pellet 推理物化缓存: ontologyId → 已物化的推断三元组数
     * 记录哪些本体已经完成过 Pellet 推理物化，避免重复推理。
     */
    private final ConcurrentHashMap<String, Boolean> pelletMaterialized = new ConcurrentHashMap<>();

    /**
     * 获取 TDB2 Dataset 实例（供其他 Service 使用）
     */
    public Dataset getDataset() {
        return tdb2Dataset;
    }

    /**
     * 初始化 TDB2 Dataset
     */
    @PostConstruct
    public void init() {
        try {
            Files.createDirectories(Paths.get(tdb2StoragePath));
            tdb2Dataset = TDB2Factory.connectDataset(tdb2StoragePath);
            log.info("Jena TDB2 初始化成功, 存储路径: {}", tdb2StoragePath);

            // 恢复已有的命名模型列表（必须在事务内执行），并触发 Pellet 推理物化
            List<String> existingModels = new ArrayList<>();
            tdb2Dataset.begin(ReadWrite.READ);
            try {
                Iterator<String> names = tdb2Dataset.listNames();
                while (names.hasNext()) {
                    existingModels.add(names.next());
                }
            } finally {
                tdb2Dataset.end();
            }
            if (!existingModels.isEmpty()) {
                log.info("TDB2 已有 {} 个持久化本体: {}", existingModels.size(), existingModels);
            }

            // 启动内嵌 Fuseki Server（共享同一个 TDB2 Dataset）
            if (fusekiEmbeddedEnabled) {
                startEmbeddedFuseki();
            }

            // 对所有已加载的本体触发 Pellet OWL-DL + SWRL 推理物化
            for (String modelId : existingModels) {
                try {
                    materializePelletInferences(modelId);
                } catch (Exception e) {
                    log.warn("[Pellet] 启动时推理物化失败 ({}): {}", modelId, e.getMessage());
                }
            }
        } catch (Exception e) {
            log.error("TDB2 初始化失败", e);
            throw new RuntimeException("Jena TDB2 初始化失败: " + e.getMessage(), e);
        }
    }

    /**
     * 关闭内嵌 Fuseki Server 和 TDB2 Dataset
     */
    @PreDestroy
    public void destroy() {
        if (fusekiServer != null) {
            try {
                fusekiServer.stop();
                log.info("内嵌 Fuseki Server 已停止 (端口 {})", fusekiEmbeddedPort);
            } catch (Exception e) {
                log.warn("Fuseki Server 停止异常", e);
            }
        }
        if (tdb2Dataset != null) {
            try {
                tdb2Dataset.close();
                log.info("TDB2 Dataset 已关闭");
            } catch (Exception e) {
                log.warn("TDB2 关闭异常", e);
            }
        }
    }

    /**
     * 启动内嵌 Fuseki Server，与 TDB2 共享同一个 Dataset
     * 提供 SPARQL HTTP 端点和 Fuseki Web UI
     */
    private void startEmbeddedFuseki() {
        try {
            fusekiServer = FusekiServer.create()
                    .port(fusekiEmbeddedPort)
                    .add("/" + fusekiDatasetName, tdb2Dataset)
                    .verbose(true)
                    .build();
            fusekiServer.start();
            log.info("内嵌 Fuseki Server 启动成功: http://localhost:{}/{}/sparql", fusekiEmbeddedPort, fusekiDatasetName);
            log.info("Fuseki Web UI: http://localhost:{}/", fusekiEmbeddedPort);
        } catch (Throwable t) {
            log.warn("内嵌 Fuseki Server 启动失败 (端口 {} 可能被占用，不影响主服务): {}", fusekiEmbeddedPort, t.getMessage());
        }
    }

    // ==================== HermiT: OWL 2 DL 推理 ====================

    /**
     * 通过反射创建 HermiT OWLReasonerFactory
     */
    @SuppressWarnings("unchecked")
    private OWLReasonerFactory createHermiTFactory() {
        for (String className : HERMIT_FACTORY_CANDIDATES) {
            try {
                Class<? extends OWLReasonerFactory> clazz =
                        (Class<? extends OWLReasonerFactory>) Class.forName(className);
                log.info("成功加载 HermiT 推理器: {}", className);
                return clazz.getDeclaredConstructor().newInstance();
            } catch (ClassNotFoundException ignored) {
                // 尝试下一个候选
            } catch (Exception e) {
                throw new BusinessException("HermiT 推理器初始化失败 (" + className + "): " + e.getMessage());
            }
        }
        throw new BusinessException("HermiT 推理器未找到，请确认 hermit 依赖已正确添加到 pom.xml");
    }

    /**
     * 使用 HermiT 对 TTL 文件执行 OWL 2 DL 一致性检查
     */
    public HermiTCheckResult checkConsistencyWithHermiT(String ttlPath) {
        try {
            log.info("使用 HermiT 执行 OWL 2 DL 一致性检查: {}", ttlPath);

            OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
            OWLOntology ontology;

            if (ttlPath != null && Files.exists(Paths.get(ttlPath))) {
                ontology = manager.loadOntologyFromOntologyDocument(
                        IRI.create(Paths.get(ttlPath).toUri()));
            } else {
                throw new BusinessException("TTL 文件不存在: " + ttlPath);
            }

            return doHermiTCheck(ontology);

        } catch (BusinessException e) {
            throw e;
        } catch (OWLOntologyCreationException e) {
            log.error("HermiT 推理失败: 无法加载本体", e);
            throw new BusinessException("HermiT 推理失败: 无法加载本体 - " + e.getMessage());
        } catch (Exception e) {
            log.error("HermiT 推理失败", e);
            throw new BusinessException("HermiT 推理失败: " + e.getMessage());
        }
    }

    /**
     * 使用 HermiT 对数据库中的本体数据执行 OWL 2 DL 一致性检查
     */
    public HermiTCheckResult checkConsistencyWithHermiT(Ontology ontology, List<ObjectType> objectTypes, List<LinkType> linkTypes) {
        try {
            log.info("使用 HermiT 检查本体一致性: {} ({})", ontology.getName(), ontology.getId());

            OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
            OWLDataFactory df = manager.getOWLDataFactory();

            String baseUri = "http://ontomind.com/ontology/" + ontology.getId() + "#";
            IRI ontologyIri = IRI.create(baseUri.substring(0, baseUri.length() - 1));

            OWLOntology owlOntology = manager.createOntology(ontologyIri);

            // 添加本体注解
            if (ontology.getName() != null) {
                OWLAnnotation labelAnnotation = df.getOWLAnnotation(df.getRDFSLabel(),
                        df.getOWLLiteral(ontology.getName(), "zh"));
                manager.applyChange(new AddOntologyAnnotation(owlOntology, labelAnnotation));
            }
            if (ontology.getDescription() != null) {
                OWLAnnotation commentAnnotation = df.getOWLAnnotation(df.getRDFSComment(),
                        df.getOWLLiteral(ontology.getDescription(), "zh"));
                manager.applyChange(new AddOntologyAnnotation(owlOntology, commentAnnotation));
            }

            // 构建 IRI -> OWLClass 映射
            Map<String, OWLClass> classMap = new HashMap<>();
            for (ObjectType ot : objectTypes) {
                String iriStr = (ot.getIri() != null && !ot.getIri().isEmpty())
                        ? ot.getIri() : baseUri + "Class_" + ot.getId();
                OWLClass cls = df.getOWLClass(IRI.create(iriStr));
                classMap.put(iriStr, cls);
                classMap.put(ot.getId(), cls);

                manager.addAxiom(owlOntology, df.getOWLDeclarationAxiom(cls));
                if (ot.getLabel() != null) {
                    OWLAnnotationAssertionAxiom labelAxiom = df.getOWLAnnotationAssertionAxiom(
                            cls.getIRI(), df.getOWLAnnotation(df.getRDFSLabel(),
                                    df.getOWLLiteral(ot.getLabel(), "zh")));
                    manager.addAxiom(owlOntology, labelAxiom);
                }
            }

            // 添加子类关系
            for (ObjectType ot : objectTypes) {
                if (ot.getParentIri() != null && !ot.getParentIri().isEmpty()) {
                    OWLClass child = classMap.get(ot.getId());
                    OWLClass parent = classMap.get(ot.getParentIri());
                    if (child != null && parent != null) {
                        manager.addAxiom(owlOntology, df.getOWLSubClassOfAxiom(child, parent));
                    }
                }
            }

            // 添加对象属性（注意：importTtl 中 DatatypeProperty 也被存入 LinkType，
            // 需要过滤掉 range 为 XSD 数据类型的属性，避免同一个 IRI 被同时声明为
            // OWLObjectProperty 和 OWLDataProperty 导致 Pellet 推理不一致）
            Set<String> xsdDataPropIris = new HashSet<>();
            for (LinkType lt : linkTypes) {
                String rangeType = lt.getTargetType();
                // 如果 range 是 XSD 数据类型（如 xsd:string），则该属性实际上是数据属性
                if (rangeType != null && (rangeType.startsWith("http://www.w3.org/2001/XMLSchema#")
                        || rangeType.startsWith("http://www.w3.org/2000/10/XMLSchema#")
                        || rangeType.startsWith("http://www.w3.org/2001/XMLSchema#"))) {
                    xsdDataPropIris.add(lt.getIri());
                }
            }

            for (LinkType lt : linkTypes) {
                String propIriStr = (lt.getIri() != null && !lt.getIri().isEmpty())
                        ? lt.getIri() : baseUri + "Property_" + lt.getId();

                // 跳过数据属性（range 为 XSD 类型的属性由 propertiesJson 或 TTL 负责声明）
                if (xsdDataPropIris.contains(lt.getIri())) {
                    log.debug("跳过数据属性（range为XSD类型）: {} -> {}", propIriStr, lt.getTargetType());
                    continue;
                }

                OWLObjectProperty prop = df.getOWLObjectProperty(IRI.create(propIriStr));

                manager.addAxiom(owlOntology, df.getOWLDeclarationAxiom(prop));
                if (lt.getLabel() != null) {
                    OWLAnnotationAssertionAxiom labelAxiom = df.getOWLAnnotationAssertionAxiom(
                            prop.getIRI(), df.getOWLAnnotation(df.getRDFSLabel(),
                                    df.getOWLLiteral(lt.getLabel(), "zh")));
                    manager.addAxiom(owlOntology, labelAxiom);
                }

                if (lt.getSourceType() != null && !lt.getSourceType().isEmpty()) {
                    OWLClass domain = classMap.get(lt.getSourceType());
                    if (domain != null) {
                        manager.addAxiom(owlOntology, df.getOWLObjectPropertyDomainAxiom(prop, domain));
                    }
                }
                if (lt.getTargetType() != null && !lt.getTargetType().isEmpty()) {
                    OWLClass range = classMap.get(lt.getTargetType());
                    if (range != null) {
                        manager.addAxiom(owlOntology, df.getOWLObjectPropertyRangeAxiom(prop, range));
                    }
                }
            }

            // 添加数据属性（DatatypeProperty）从 ObjectType 的 propertiesJson 中提取
            com.fasterxml.jackson.databind.ObjectMapper jsonMapper = new com.fasterxml.jackson.databind.ObjectMapper();
            Set<String> dbDataPropIriSet = new HashSet<>();  // 记录从 DB 构建的数据属性 IRI，避免与 TTL 加载重复
            for (ObjectType ot : objectTypes) {
                if (ot.getPropertiesJson() != null && !ot.getPropertiesJson().isBlank()) {
                    try {
                        java.util.List<java.util.Map<String, String>> dataProps = jsonMapper.readValue(
                                ot.getPropertiesJson(), java.util.List.class);
                        OWLClass domainCls = classMap.get(ot.getIri() != null ? ot.getIri() : ot.getId());
                        for (java.util.Map<String, String> dp : dataProps) {
                            String dpIri = dp.getOrDefault("iri", baseUri + "dp_" + java.util.UUID.randomUUID().toString().substring(0, 8));
                            OWLDataProperty dataProp = df.getOWLDataProperty(IRI.create(dpIri));
                            manager.addAxiom(owlOntology, df.getOWLDeclarationAxiom(dataProp));
                            dbDataPropIriSet.add(dpIri);
                            String dpLabel = dp.get("label");
                            if (dpLabel != null && !dpLabel.isBlank()) {
                                OWLAnnotationAssertionAxiom labelAxiom = df.getOWLAnnotationAssertionAxiom(
                                        dataProp.getIRI(), df.getOWLAnnotation(df.getRDFSLabel(),
                                                df.getOWLLiteral(dpLabel, "zh")));
                                manager.addAxiom(owlOntology, labelAxiom);
                            }
                            if (domainCls != null) {
                                manager.addAxiom(owlOntology, df.getOWLDataPropertyDomainAxiom(dataProp, domainCls));
                            }
                            String dpRange = expandXsdTypeUri(dp.get("range"));
                            if (dpRange != null && !dpRange.isBlank()) {
                                OWLDatatype datatype = df.getOWLDatatype(IRI.create(dpRange));
                                manager.addAxiom(owlOntology, df.getOWLDataPropertyRangeAxiom(dataProp, datatype));
                            } else {
                                manager.addAxiom(owlOntology, df.getOWLDataPropertyRangeAxiom(dataProp, df.getStringOWLDatatype()));
                            }
                        }
                    } catch (Exception e) {
                        log.warn("解析 ObjectType {} 的 propertiesJson 失败: {}", ot.getId(), e.getMessage());
                    }
                }
            }

            // 尝试从 TTL 文件中加载个体（Named Individuals）和数据属性声明以支持实例推理
            if (ontology.getTtlPath() != null && Files.exists(Paths.get(ontology.getTtlPath()))) {
                try {
                    OWLOntologyManager ttlManager = OWLManager.createOWLOntologyManager();
                    OWLOntology ttlOntology = ttlManager.loadOntologyFromOntologyDocument(
                            IRI.create(Paths.get(ontology.getTtlPath()).toUri()));
                    int individualCount = 0;
                    int dpCount = 0;
                    // 添加个体、数据属性声明和相关公理，避免与已构建的类/对象属性定义冲突
                    for (OWLAxiom axiom : ttlOntology.getAxioms()) {
                        if (axiom instanceof OWLDeclarationAxiom) {
                            OWLDeclarationAxiom decl = (OWLDeclarationAxiom) axiom;
                            if (decl.getEntity() instanceof OWLNamedIndividual) {
                                manager.addAxiom(owlOntology, decl);
                                individualCount++;
                            } else if (decl.getEntity() instanceof OWLDataProperty) {
                                // 跳过已从 propertiesJson 构建的数据属性声明，避免重复
                                String propIri = decl.getEntity().getIRI().toString();
                                if (!dbDataPropIriSet.contains(propIri)) {
                                    manager.addAxiom(owlOntology, decl);
                                    dpCount++;
                                }
                            }
                        } else if (axiom instanceof OWLClassAssertionAxiom
                                || axiom instanceof OWLObjectPropertyAssertionAxiom
                                || axiom instanceof OWLDataPropertyAssertionAxiom
                                || axiom instanceof OWLDataPropertyDomainAxiom) {
                            manager.addAxiom(owlOntology, axiom);
                        } else if (axiom instanceof OWLDataPropertyRangeAxiom) {
                            // 跳过已从 propertiesJson 构建的 range 声明，避免重复或冲突
                            OWLDataPropertyRangeAxiom rangeAxiom = (OWLDataPropertyRangeAxiom) axiom;
                            String propIri = rangeAxiom.getProperty().asOWLDataProperty().getIRI().toString();
                            if (!dbDataPropIriSet.contains(propIri)) {
                                manager.addAxiom(owlOntology, axiom);
                            }
                        } else if (axiom instanceof OWLSubDataPropertyOfAxiom) {
                            manager.addAxiom(owlOntology, axiom);
                        }
                    }
                    if (individualCount > 0 || dpCount > 0) {
                        log.info("从 TTL 文件加载了 {} 个个体和 {} 个数据属性声明到本体中，用于推理", individualCount, dpCount);
                    }
                } catch (Exception e) {
                    log.warn("加载 TTL 文件中的个体和数据属性失败，继续使用 DB 数据进行推理: {}", e.getMessage());
                }
            }

            return doHermiTCheck(owlOntology);

        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("HermiT 推理失败", e);
            throw new BusinessException("HermiT 推理失败: " + e.getMessage());
        }
    }

    /**
     * 核心推理逻辑：使用 HermiT 对 OWL API 本体执行一致性检查
     */
    private HermiTCheckResult doHermiTCheck(OWLOntology owlOntology) {
        try {
            OWLReasonerFactory hermitFactory = createHermiTFactory();
            OWLReasoner reasoner = hermitFactory.createReasoner(owlOntology);
            OWLDataFactory df = owlOntology.getOWLOntologyManager().getOWLDataFactory();

            long startPrep = System.currentTimeMillis();
            reasoner.precomputeInferences(InferenceType.CLASS_HIERARCHY,
                    InferenceType.OBJECT_PROPERTY_HIERARCHY,
                    InferenceType.DATA_PROPERTY_HIERARCHY);
            long prepTime = System.currentTimeMillis() - startPrep;
            log.info("HermiT 预计算完成, 耗时: {}ms", prepTime);

            boolean consistent = reasoner.isConsistent();
            log.info("HermiT 一致性检查结果: {}", consistent);

            List<String> inconsistencies = new ArrayList<>();
            List<String> unsatisfiableClasses = new ArrayList<>();
            Map<String, List<String>> inferredHierarchy = new LinkedHashMap<>();
            Map<String, List<String>> inferredPropertyHierarchy = new LinkedHashMap<>();

            if (!consistent) {
                inconsistencies.add("本体不一致: 存在逻辑矛盾，请检查类定义、属性约束或个体声明");

                // 尝试获取不一致的解释
                try {
                    for (OWLClass cls : owlOntology.getClassesInSignature()) {
                        if (!reasoner.isSatisfiable(cls)) {
                            String name = new SimpleShortFormProvider().getShortForm(cls);
                            unsatisfiableClasses.add(name + " (" + cls.getIRI() + ")");
                        }
                    }
                } catch (Exception ignored) {}
            }

            // 检查不可满足类
            if (consistent) {
                ShortFormProvider sfp = new SimpleShortFormProvider();
                for (OWLClass cls : owlOntology.getClassesInSignature()) {
                    if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                    if (!reasoner.isSatisfiable(cls)) {
                        String name = sfp.getShortForm(cls);
                        unsatisfiableClasses.add(name + " (" + cls.getIRI() + ")");
                        inconsistencies.add("不可满足类: " + name + " 被推断为等同于 owl:Nothing");
                    }
                }
            }

            // 推断类层次结构
            ShortFormProvider sfp = new SimpleShortFormProvider();
            for (OWLClass cls : owlOntology.getClassesInSignature()) {
                if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                NodeSet<OWLClass> subClasses = reasoner.getSubClasses(cls, false);
                List<String> subClassNames = subClasses.entities()
                        .filter(c -> !c.isOWLNothing())
                        .map(c -> sfp.getShortForm(c))
                        .sorted()
                        .collect(Collectors.toList());
                if (!subClassNames.isEmpty()) {
                    inferredHierarchy.put(sfp.getShortForm(cls), subClassNames);
                }
            }

            // 推断对象属性层次
            for (OWLObjectProperty prop : owlOntology.getObjectPropertiesInSignature()) {
                if (prop.isOWLTopObjectProperty() || prop.isOWLBottomObjectProperty()) continue;
                NodeSet<OWLObjectPropertyExpression> subProps = reasoner.getSubObjectProperties(prop, false);
                List<String> subPropNames = subProps.entities()
                        .filter(p -> !p.isOWLBottomObjectProperty())
                        .map(p -> p instanceof OWLObjectProperty ? sfp.getShortForm((OWLObjectProperty) p) : p.toString())
                        .sorted()
                        .collect(Collectors.toList());
                if (!subPropNames.isEmpty()) {
                    inferredPropertyHierarchy.put(sfp.getShortForm(prop), subPropNames);
                }
            }

            // ==================== 能力1增强: 本体一致性检测 ====================

            // 等价类检测 — 发现语义上等价的概念
            Map<String, List<String>> equivalentClasses = new LinkedHashMap<>();
            for (OWLClass cls : owlOntology.getClassesInSignature()) {
                if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                try {
                    Node<OWLClass> equiv = reasoner.getEquivalentClasses(cls);
                    List<String> equivNames = equiv.entities()
                            .filter(c -> !c.equals(cls) && !c.isOWLThing() && !c.isOWLNothing())
                            .map(c -> sfp.getShortForm(c))
                            .sorted()
                            .collect(Collectors.toList());
                    if (!equivNames.isEmpty()) {
                        equivalentClasses.put(sfp.getShortForm(cls), equivNames);
                    }
                } catch (Exception ignored) {}
            }

            // 互斥类检测 — 发现不能同时属于的概念
            Map<String, List<String>> disjointClasses = new LinkedHashMap<>();
            for (OWLClass cls : owlOntology.getClassesInSignature()) {
                if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                try {
                    NodeSet<OWLClass> disjoint = reasoner.getDisjointClasses(cls);
                    List<String> disjointNames = disjoint.entities()
                            .filter(c -> !c.isOWLNothing())
                            .map(c -> sfp.getShortForm(c))
                            .sorted()
                            .collect(Collectors.toList());
                    if (!disjointNames.isEmpty()) {
                        disjointClasses.put(sfp.getShortForm(cls), disjointNames);
                    }
                } catch (Exception ignored) {}
            }

            // 如果存在互斥类冲突（某个不可满足类参与了互斥关系）
            if (!consistent && !unsatisfiableClasses.isEmpty()) {
                for (OWLClass cls : owlOntology.getClassesInSignature()) {
                    if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                    if (!reasoner.isSatisfiable(cls)) {
                        try {
                            NodeSet<OWLClass> disjoint = reasoner.getDisjointClasses(cls);
                            for (OWLClass dc : disjoint.entities().collect(Collectors.toList())) {
                                if (!dc.isOWLNothing()) {
                                    inconsistencies.add("互斥冲突: " + sfp.getShortForm(cls)
                                            + " 与 " + sfp.getShortForm(dc) + " 声明互斥，但存在个体同时属于两者");
                                }
                            }
                        } catch (Exception ignored) {}
                    }
                }
            }

            // ==================== 能力2增强: 类层级关系推理 ====================

            // 推断超类 — 发现隐含的父类关系
            Map<String, List<String>> inferredSuperClasses = new LinkedHashMap<>();
            for (OWLClass cls : owlOntology.getClassesInSignature()) {
                if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                try {
                    NodeSet<OWLClass> superClasses = reasoner.getSuperClasses(cls, false);
                    List<String> superClassNames = superClasses.entities()
                            .filter(c -> !c.isOWLThing())
                            .map(c -> sfp.getShortForm(c))
                            .sorted()
                            .collect(Collectors.toList());
                    if (!superClassNames.isEmpty()) {
                        inferredSuperClasses.put(sfp.getShortForm(cls), superClassNames);
                    }
                } catch (Exception ignored) {}
            }

            // ==================== 能力3: 实例归属判断 ====================

            Map<String, List<String>> inferredIndividualTypes = new LinkedHashMap<>();
            Map<String, List<String>> classInstances = new LinkedHashMap<>();
            int totalIndividuals = 0;

            try {
                for (OWLNamedIndividual individual : owlOntology.getIndividualsInSignature()) {
                    totalIndividuals++;
                    try {
                        // 获取个体的推断类型（直接+间接）
                        NodeSet<OWLClass> types = reasoner.getTypes(individual, false);
                        List<String> typeNames = types.entities()
                                .filter(c -> !c.isOWLThing())
                                .map(c -> sfp.getShortForm(c))
                                .sorted()
                                .collect(Collectors.toList());
                        if (!typeNames.isEmpty()) {
                            inferredIndividualTypes.put(sfp.getShortForm(individual), typeNames);
                        }
                    } catch (Exception ignored) {}
                }

                // 获取每个类的所有实例
                for (OWLClass cls : owlOntology.getClassesInSignature()) {
                    if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                    try {
                        NodeSet<OWLNamedIndividual> instances = reasoner.getInstances(cls, false);
                        List<String> instanceNames = instances.entities()
                                .map(i -> sfp.getShortForm(i))
                                .sorted()
                                .collect(Collectors.toList());
                        if (!instanceNames.isEmpty()) {
                            classInstances.put(sfp.getShortForm(cls), instanceNames);
                        }
                    } catch (Exception ignored) {}
                }
            } catch (Exception e) {
                log.warn("实例推理部分失败: {}", e.getMessage());
            }

            // ==================== 能力4: 属性与关系推导 ====================

            Map<String, List<String>> propertyCharacteristics = new LinkedHashMap<>();
            Map<String, String> inverseProperties = new LinkedHashMap<>();
            Map<String, List<String>> equivalentProperties = new LinkedHashMap<>();

            for (OWLObjectProperty prop : owlOntology.getObjectPropertiesInSignature()) {
                if (prop.isOWLTopObjectProperty() || prop.isOWLBottomObjectProperty()) continue;
                String propName = sfp.getShortForm(prop);
                List<String> characteristics = new ArrayList<>();

                try {
                    // 检测各种属性特征（包括通过推理隐含获得的特征）
                    if (reasoner.isEntailed(df.getOWLFunctionalObjectPropertyAxiom(prop))) {
                        characteristics.add("函数性(Functional)");
                    }
                    if (reasoner.isEntailed(df.getOWLInverseFunctionalObjectPropertyAxiom(prop))) {
                        characteristics.add("反函数性(InverseFunctional)");
                    }
                    if (reasoner.isEntailed(df.getOWLTransitiveObjectPropertyAxiom(prop))) {
                        characteristics.add("传递性(Transitive)");
                    }
                    if (reasoner.isEntailed(df.getOWLSymmetricObjectPropertyAxiom(prop))) {
                        characteristics.add("对称性(Symmetric)");
                    }
                    if (reasoner.isEntailed(df.getOWLAsymmetricObjectPropertyAxiom(prop))) {
                        characteristics.add("非对称性(Asymmetric)");
                    }
                    if (reasoner.isEntailed(df.getOWLIrreflexiveObjectPropertyAxiom(prop))) {
                        characteristics.add("非自反性(Irreflexive)");
                    }
                    if (reasoner.isEntailed(df.getOWLReflexiveObjectPropertyAxiom(prop))) {
                        characteristics.add("自反性(Reflexive)");
                    }
                } catch (Exception e) {
                    log.debug("属性特征检测失败 ({}): {}", propName, e.getMessage());
                }

                if (!characteristics.isEmpty()) {
                    propertyCharacteristics.put(propName, characteristics);
                }

                // 检测逆属性
                try {
                    Node<OWLObjectPropertyExpression> inverseProps = reasoner.getInverseObjectProperties(prop);
                    List<String> inverseNames = inverseProps.entities()
                            .filter(p -> !p.isOWLBottomObjectProperty())
                            .map(p -> p instanceof OWLObjectProperty ? sfp.getShortForm((OWLObjectProperty) p) : p.toString())
                            .sorted()
                            .collect(Collectors.toList());
                    if (!inverseNames.isEmpty()) {
                        inverseProperties.put(propName, String.join(", ", inverseNames));
                    }
                } catch (Exception ignored) {}

                // 检测等价属性
                try {
                    Node<OWLObjectPropertyExpression> equivProps = reasoner.getEquivalentObjectProperties(prop);
                    List<String> equivNames = equivProps.entities()
                            .filter(p -> !p.equals(prop) && !p.isOWLTopObjectProperty() && !p.isOWLBottomObjectProperty())
                            .map(p -> p instanceof OWLObjectProperty ? sfp.getShortForm((OWLObjectProperty) p) : p.toString())
                            .sorted()
                            .collect(Collectors.toList());
                    if (!equivNames.isEmpty()) {
                        equivalentProperties.put(propName, equivNames);
                    }
                } catch (Exception ignored) {}
            }

            int totalClasses = (int) owlOntology.classesInSignature().count();
            int totalObjProps = (int) owlOntology.objectPropertiesInSignature().count();
            int totalDataProps = (int) owlOntology.dataPropertiesInSignature().count();
            int totalAxioms = owlOntology.getAxiomCount();

            // ==================== 能力5: 数据属性推导 ====================
            Map<String, List<String>> inferredDataPropertyHierarchy = new LinkedHashMap<>();
            Map<String, List<String>> dataPropertyDomains = new LinkedHashMap<>();
            for (OWLDataProperty dp : owlOntology.getDataPropertiesInSignature()) {
                if (dp.isOWLTopDataProperty() || dp.isOWLBottomDataProperty()) continue;
                String dpName = sfp.getShortForm(dp);
                // 推断子数据属性
                try {
                    NodeSet<OWLDataProperty> subProps = reasoner.getSubDataProperties(dp, false);
                    List<String> subNames = subProps.entities()
                            .filter(p -> !p.isOWLBottomDataProperty() && !p.equals(dp))
                            .map(p -> sfp.getShortForm(p))
                            .sorted()
                            .collect(Collectors.toList());
                    if (!subNames.isEmpty()) {
                        inferredDataPropertyHierarchy.put(dpName, subNames);
                    }
                } catch (Exception ignored) {}
                // 数据属性的定义域
                try {
                    NodeSet<OWLClass> domainNodes = reasoner.getDataPropertyDomains(dp, false);
                    List<String> domainNames = domainNodes.entities()
                            .filter(c -> !c.isOWLThing() && !c.isOWLNothing())
                            .map(c -> sfp.getShortForm(c))
                            .sorted()
                            .collect(Collectors.toList());
                    if (!domainNames.isEmpty()) {
                        dataPropertyDomains.put(dpName, domainNames);
                    }
                } catch (Exception ignored) {}
            }

            // ==================== 能力6: SWRL 规则推导 ====================
            List<String> swrlRuleResults = new ArrayList<>();
            try {
                // 检查本体中是否包含 SWRL 规则（swrl:Imp 公理）
                var swrlAxioms = owlOntology.getAxioms(org.semanticweb.owlapi.model.AxiomType.SWRL_RULE);
                if (!swrlAxioms.isEmpty()) {
                    for (var rule : swrlAxioms) {
                        String ruleStr = rule.toString();
                        swrlRuleResults.add("SWRL 规则: " + (ruleStr.length() > 200 ? ruleStr.substring(0, 200) + "..." : ruleStr));
                    }
                    log.info("HermiT 检测到 {} 条 SWRL 规则", swrlAxioms.size());
                } else {
                    swrlRuleResults.add("当前本体未定义 SWRL 规则（swrl:Imp），如需规则推理请在 TTL 中声明 SWRL 规则");
                }
            } catch (Exception e) {
                log.debug("SWRL 规则检测失败: {}", e.getMessage());
                swrlRuleResults.add("SWRL 规则检测不支持或失败: " + e.getMessage());
            }

            return HermiTCheckResult.builder()
                    .consistent(consistent)
                    .unsatisfiableClasses(unsatisfiableClasses)
                    .inconsistencies(inconsistencies)
                    .inferredHierarchy(inferredHierarchy)
                    .inferredPropertyHierarchy(inferredPropertyHierarchy)
                    .equivalentClasses(equivalentClasses)
                    .disjointClasses(disjointClasses)
                    .inferredSuperClasses(inferredSuperClasses)
                    .totalIndividuals(totalIndividuals)
                    .inferredIndividualTypes(inferredIndividualTypes)
                    .classInstances(classInstances)
                    .propertyCharacteristics(propertyCharacteristics)
                    .inverseProperties(inverseProperties)
                    .equivalentProperties(equivalentProperties)
                    .inferredDataPropertyHierarchy(inferredDataPropertyHierarchy)
                    .dataPropertyDomains(dataPropertyDomains)
                    .swrlRuleResults(swrlRuleResults)
                    .totalClasses(totalClasses)
                    .totalObjectProperties(totalObjProps)
                    .totalDatatypeProperties(totalDataProps)
                    .totalAxioms(totalAxioms)
                    .reasonerName("HermiT")
                    .reasonerVersion("1.3.8.500")
                    .preparationTimeMs(prepTime)
                    .build();

        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("HermiT 推理执行异常", e);
            throw new BusinessException("HermiT 推理失败: " + e.getMessage());
        }
    }

    // ==================== Pellet: OWL 2 DL 推理 ====================

    /**
     * 使用 Pellet 对 TTL 文件执行 OWL 2 DL 一致性检查
     */
    public HermiTCheckResult checkConsistencyWithPellet(String ttlPath) {
        try {
            log.info("使用 Pellet 执行 OWL 2 DL 一致性检查: {}", ttlPath);

            OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
            OWLOntology ontology;

            if (ttlPath != null && Files.exists(Paths.get(ttlPath))) {
                ontology = manager.loadOntologyFromOntologyDocument(
                        IRI.create(Paths.get(ttlPath).toUri()));
            } else {
                throw new BusinessException("TTL 文件不存在: " + ttlPath);
            }

            return doPelletCheck(ontology);

        } catch (BusinessException e) {
            throw e;
        } catch (OWLOntologyCreationException e) {
            log.error("Pellet 推理失败: 无法加载本体", e);
            throw new BusinessException("Pellet 推理失败: 无法加载本体 - " + e.getMessage());
        } catch (Exception e) {
            log.error("Pellet 推理失败", e);
            throw new BusinessException("Pellet 推理失败: " + e.getMessage());
        }
    }

    /**
     * 使用 Pellet 对数据库中的本体数据执行 OWL 2 DL 一致性检查
     */
    public HermiTCheckResult checkConsistencyWithPellet(Ontology ontology, List<ObjectType> objectTypes, List<LinkType> linkTypes) {
        try {
            log.info("使用 Pellet 检查本体一致性: {} ({})", ontology.getName(), ontology.getId());

            OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
            OWLDataFactory df = manager.getOWLDataFactory();

            String baseUri = "http://ontomind.com/ontology/" + ontology.getId() + "#";
            IRI ontologyIri = IRI.create(baseUri.substring(0, baseUri.length() - 1));

            OWLOntology owlOntology = manager.createOntology(ontologyIri);

            // 添加本体注解
            if (ontology.getName() != null) {
                OWLAnnotation labelAnnotation = df.getOWLAnnotation(df.getRDFSLabel(),
                        df.getOWLLiteral(ontology.getName(), "zh"));
                manager.applyChange(new AddOntologyAnnotation(owlOntology, labelAnnotation));
            }
            if (ontology.getDescription() != null) {
                OWLAnnotation commentAnnotation = df.getOWLAnnotation(df.getRDFSComment(),
                        df.getOWLLiteral(ontology.getDescription(), "zh"));
                manager.applyChange(new AddOntologyAnnotation(owlOntology, commentAnnotation));
            }

            // 构建 IRI -> OWLClass 映射
            Map<String, OWLClass> classMap = new HashMap<>();
            for (ObjectType ot : objectTypes) {
                String iriStr = (ot.getIri() != null && !ot.getIri().isEmpty())
                        ? ot.getIri() : baseUri + "Class_" + ot.getId();
                OWLClass cls = df.getOWLClass(IRI.create(iriStr));
                classMap.put(iriStr, cls);
                classMap.put(ot.getId(), cls);

                manager.addAxiom(owlOntology, df.getOWLDeclarationAxiom(cls));
                if (ot.getLabel() != null) {
                    OWLAnnotationAssertionAxiom labelAxiom = df.getOWLAnnotationAssertionAxiom(
                            cls.getIRI(), df.getOWLAnnotation(df.getRDFSLabel(),
                                    df.getOWLLiteral(ot.getLabel(), "zh")));
                    manager.addAxiom(owlOntology, labelAxiom);
                }
            }

            // 添加子类关系
            for (ObjectType ot : objectTypes) {
                if (ot.getParentIri() != null && !ot.getParentIri().isEmpty()) {
                    OWLClass child = classMap.get(ot.getId());
                    OWLClass parent = classMap.get(ot.getParentIri());
                    if (child != null && parent != null) {
                        manager.addAxiom(owlOntology, df.getOWLSubClassOfAxiom(child, parent));
                    }
                }
            }

            // 添加对象属性（注意：importTtl 中 DatatypeProperty 也被存入 LinkType，
            // 需要过滤掉 range 为 XSD 数据类型的属性，避免同一个 IRI 被同时声明为
            // OWLObjectProperty 和 OWLDataProperty 导致 Pellet 推理不一致）
            Set<String> xsdDataPropIris = new HashSet<>();
            for (LinkType lt : linkTypes) {
                String rangeType = lt.getTargetType();
                // 如果 range 是 XSD 数据类型（如 xsd:string），则该属性实际上是数据属性
                if (rangeType != null && (rangeType.startsWith("http://www.w3.org/2001/XMLSchema#")
                        || rangeType.startsWith("http://www.w3.org/2000/10/XMLSchema#")
                        || rangeType.startsWith("http://www.w3.org/2001/XMLSchema#"))) {
                    xsdDataPropIris.add(lt.getIri());
                }
            }

            for (LinkType lt : linkTypes) {
                String propIriStr = (lt.getIri() != null && !lt.getIri().isEmpty())
                        ? lt.getIri() : baseUri + "Property_" + lt.getId();

                // 跳过数据属性（range 为 XSD 类型的属性由 propertiesJson 或 TTL 负责声明）
                if (xsdDataPropIris.contains(lt.getIri())) {
                    log.debug("跳过数据属性（range为XSD类型）: {} -> {}", propIriStr, lt.getTargetType());
                    continue;
                }

                OWLObjectProperty prop = df.getOWLObjectProperty(IRI.create(propIriStr));

                manager.addAxiom(owlOntology, df.getOWLDeclarationAxiom(prop));
                if (lt.getLabel() != null) {
                    OWLAnnotationAssertionAxiom labelAxiom = df.getOWLAnnotationAssertionAxiom(
                            prop.getIRI(), df.getOWLAnnotation(df.getRDFSLabel(),
                                    df.getOWLLiteral(lt.getLabel(), "zh")));
                    manager.addAxiom(owlOntology, labelAxiom);
                }

                if (lt.getSourceType() != null && !lt.getSourceType().isEmpty()) {
                    OWLClass domain = classMap.get(lt.getSourceType());
                    if (domain != null) {
                        manager.addAxiom(owlOntology, df.getOWLObjectPropertyDomainAxiom(prop, domain));
                    }
                }
                if (lt.getTargetType() != null && !lt.getTargetType().isEmpty()) {
                    OWLClass range = classMap.get(lt.getTargetType());
                    if (range != null) {
                        manager.addAxiom(owlOntology, df.getOWLObjectPropertyRangeAxiom(prop, range));
                    }
                }
            }

            // 添加数据属性（DatatypeProperty）从 ObjectType 的 propertiesJson 中提取
            com.fasterxml.jackson.databind.ObjectMapper jsonMapper = new com.fasterxml.jackson.databind.ObjectMapper();
            Set<String> dbDataPropIriSet = new HashSet<>();  // 记录从 DB 构建的数据属性 IRI，避免与 TTL 加载重复
            for (ObjectType ot : objectTypes) {
                if (ot.getPropertiesJson() != null && !ot.getPropertiesJson().isBlank()) {
                    try {
                        java.util.List<java.util.Map<String, String>> dataProps = jsonMapper.readValue(
                                ot.getPropertiesJson(), java.util.List.class);
                        OWLClass domainCls = classMap.get(ot.getIri() != null ? ot.getIri() : ot.getId());
                        for (java.util.Map<String, String> dp : dataProps) {
                            String dpIri = dp.getOrDefault("iri", baseUri + "dp_" + java.util.UUID.randomUUID().toString().substring(0, 8));
                            OWLDataProperty dataProp = df.getOWLDataProperty(IRI.create(dpIri));
                            manager.addAxiom(owlOntology, df.getOWLDeclarationAxiom(dataProp));
                            dbDataPropIriSet.add(dpIri);
                            String dpLabel = dp.get("label");
                            if (dpLabel != null && !dpLabel.isBlank()) {
                                OWLAnnotationAssertionAxiom labelAxiom = df.getOWLAnnotationAssertionAxiom(
                                        dataProp.getIRI(), df.getOWLAnnotation(df.getRDFSLabel(),
                                                df.getOWLLiteral(dpLabel, "zh")));
                                manager.addAxiom(owlOntology, labelAxiom);
                            }
                            if (domainCls != null) {
                                manager.addAxiom(owlOntology, df.getOWLDataPropertyDomainAxiom(dataProp, domainCls));
                            }
                            String dpRange = expandXsdTypeUri(dp.get("range"));
                            if (dpRange != null && !dpRange.isBlank()) {
                                OWLDatatype datatype = df.getOWLDatatype(IRI.create(dpRange));
                                manager.addAxiom(owlOntology, df.getOWLDataPropertyRangeAxiom(dataProp, datatype));
                            } else {
                                manager.addAxiom(owlOntology, df.getOWLDataPropertyRangeAxiom(dataProp, df.getStringOWLDatatype()));
                            }
                        }
                    } catch (Exception e) {
                        log.warn("解析 ObjectType {} 的 propertiesJson 失败: {}", ot.getId(), e.getMessage());
                    }
                }
            }

            // 尝试从 TTL 文件中加载个体（Named Individuals）和数据属性声明以支持实例推理
            if (ontology.getTtlPath() != null && Files.exists(Paths.get(ontology.getTtlPath()))) {
                try {
                    OWLOntologyManager ttlManager = OWLManager.createOWLOntologyManager();
                    OWLOntology ttlOntology = ttlManager.loadOntologyFromOntologyDocument(
                            IRI.create(Paths.get(ontology.getTtlPath()).toUri()));
                    int individualCount = 0;
                    int dpCount = 0;
                    for (OWLAxiom axiom : ttlOntology.getAxioms()) {
                        if (axiom instanceof OWLDeclarationAxiom) {
                            OWLDeclarationAxiom decl = (OWLDeclarationAxiom) axiom;
                            if (decl.getEntity() instanceof OWLNamedIndividual) {
                                manager.addAxiom(owlOntology, decl);
                                individualCount++;
                            } else if (decl.getEntity() instanceof OWLDataProperty) {
                                // 跳过已从 propertiesJson 构建的数据属性声明，避免重复
                                String propIri = decl.getEntity().getIRI().toString();
                                if (!dbDataPropIriSet.contains(propIri)) {
                                    manager.addAxiom(owlOntology, decl);
                                    dpCount++;
                                }
                            }
                        } else if (axiom instanceof OWLClassAssertionAxiom
                                || axiom instanceof OWLObjectPropertyAssertionAxiom
                                || axiom instanceof OWLDataPropertyAssertionAxiom
                                || axiom instanceof OWLDataPropertyDomainAxiom) {
                            manager.addAxiom(owlOntology, axiom);
                        } else if (axiom instanceof OWLDataPropertyRangeAxiom) {
                            // 跳过已从 propertiesJson 构建的 range 声明，避免重复或冲突
                            OWLDataPropertyRangeAxiom rangeAxiom = (OWLDataPropertyRangeAxiom) axiom;
                            String propIri = rangeAxiom.getProperty().asOWLDataProperty().getIRI().toString();
                            if (!dbDataPropIriSet.contains(propIri)) {
                                manager.addAxiom(owlOntology, axiom);
                            }
                        } else if (axiom instanceof OWLSubDataPropertyOfAxiom) {
                            manager.addAxiom(owlOntology, axiom);
                        }
                    }
                    if (individualCount > 0 || dpCount > 0) {
                        log.info("从 TTL 文件加载了 {} 个个体和 {} 个数据属性声明到本体中，用于 Pellet 推理", individualCount, dpCount);
                    }
                } catch (Exception e) {
                    log.warn("加载 TTL 文件中的个体和数据属性失败，继续使用 DB 数据进行推理: {}", e.getMessage());
                }
            }

            return doPelletCheck(owlOntology);

        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Pellet 推理失败", e);
            throw new BusinessException("Pellet 推理失败: " + e.getMessage());
        }
    }

    /**
     * 核心推理逻辑：使用 Pellet 对 OWL API 本体执行一致性检查
     */
    private HermiTCheckResult doPelletCheck(OWLOntology owlOntology) {
        try {
            OWLReasonerFactory pelletFactory = new PelletReasonerFactory();
            OWLReasoner reasoner = pelletFactory.createReasoner(owlOntology);
            OWLDataFactory df = owlOntology.getOWLOntologyManager().getOWLDataFactory();

            long startPrep = System.currentTimeMillis();
            reasoner.precomputeInferences(InferenceType.CLASS_HIERARCHY,
                    InferenceType.OBJECT_PROPERTY_HIERARCHY,
                    InferenceType.DATA_PROPERTY_HIERARCHY);
            long prepTime = System.currentTimeMillis() - startPrep;
            log.info("Pellet 预计算完成, 耗时: {}ms", prepTime);

            boolean consistent = reasoner.isConsistent();
            log.info("Pellet 一致性检查结果: {}", consistent);

            List<String> inconsistencies = new ArrayList<>();
            List<String> unsatisfiableClasses = new ArrayList<>();
            Map<String, List<String>> inferredHierarchy = new LinkedHashMap<>();
            Map<String, List<String>> inferredPropertyHierarchy = new LinkedHashMap<>();

            if (!consistent) {
                inconsistencies.add("本体不一致: 存在逻辑矛盾，请检查类定义、属性约束或个体声明");

                try {
                    for (OWLClass cls : owlOntology.getClassesInSignature()) {
                        if (!reasoner.isSatisfiable(cls)) {
                            String name = new SimpleShortFormProvider().getShortForm(cls);
                            unsatisfiableClasses.add(name + " (" + cls.getIRI() + ")");
                        }
                    }
                } catch (Exception ignored) {}
            }

            // 检查不可满足类
            if (consistent) {
                ShortFormProvider sfp = new SimpleShortFormProvider();
                for (OWLClass cls : owlOntology.getClassesInSignature()) {
                    if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                    if (!reasoner.isSatisfiable(cls)) {
                        String name = sfp.getShortForm(cls);
                        unsatisfiableClasses.add(name + " (" + cls.getIRI() + ")");
                        inconsistencies.add("不可满足类: " + name + " 被推断为等同于 owl:Nothing");
                    }
                }
            }

            // 推断类层次结构
            ShortFormProvider sfp = new SimpleShortFormProvider();
            for (OWLClass cls : owlOntology.getClassesInSignature()) {
                if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                NodeSet<OWLClass> subClasses = reasoner.getSubClasses(cls, false);
                List<String> subClassNames = subClasses.entities()
                        .filter(c -> !c.isOWLNothing())
                        .map(c -> sfp.getShortForm(c))
                        .sorted()
                        .collect(Collectors.toList());
                if (!subClassNames.isEmpty()) {
                    inferredHierarchy.put(sfp.getShortForm(cls), subClassNames);
                }
            }

            // 推断对象属性层次
            for (OWLObjectProperty prop : owlOntology.getObjectPropertiesInSignature()) {
                if (prop.isOWLTopObjectProperty() || prop.isOWLBottomObjectProperty()) continue;
                NodeSet<OWLObjectPropertyExpression> subProps = reasoner.getSubObjectProperties(prop, false);
                List<String> subPropNames = subProps.entities()
                        .filter(p -> !p.isOWLBottomObjectProperty())
                        .map(p -> p instanceof OWLObjectProperty ? sfp.getShortForm((OWLObjectProperty) p) : p.toString())
                        .sorted()
                        .collect(Collectors.toList());
                if (!subPropNames.isEmpty()) {
                    inferredPropertyHierarchy.put(sfp.getShortForm(prop), subPropNames);
                }
            }

            // 等价类检测
            Map<String, List<String>> equivalentClasses = new LinkedHashMap<>();
            for (OWLClass cls : owlOntology.getClassesInSignature()) {
                if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                try {
                    Node<OWLClass> equiv = reasoner.getEquivalentClasses(cls);
                    List<String> equivNames = equiv.entities()
                            .filter(c -> !c.equals(cls) && !c.isOWLThing() && !c.isOWLNothing())
                            .map(c -> sfp.getShortForm(c))
                            .sorted()
                            .collect(Collectors.toList());
                    if (!equivNames.isEmpty()) {
                        equivalentClasses.put(sfp.getShortForm(cls), equivNames);
                    }
                } catch (Exception ignored) {}
            }

            // 互斥类检测
            Map<String, List<String>> disjointClasses = new LinkedHashMap<>();
            for (OWLClass cls : owlOntology.getClassesInSignature()) {
                if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                try {
                    NodeSet<OWLClass> disjoint = reasoner.getDisjointClasses(cls);
                    List<String> disjointNames = disjoint.entities()
                            .filter(c -> !c.isOWLNothing())
                            .map(c -> sfp.getShortForm(c))
                            .sorted()
                            .collect(Collectors.toList());
                    if (!disjointNames.isEmpty()) {
                        disjointClasses.put(sfp.getShortForm(cls), disjointNames);
                    }
                } catch (Exception ignored) {}
            }

            // 互斥冲突检测
            if (!consistent && !unsatisfiableClasses.isEmpty()) {
                for (OWLClass cls : owlOntology.getClassesInSignature()) {
                    if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                    if (!reasoner.isSatisfiable(cls)) {
                        try {
                            NodeSet<OWLClass> disjoint = reasoner.getDisjointClasses(cls);
                            for (OWLClass dc : disjoint.entities().collect(Collectors.toList())) {
                                if (!dc.isOWLNothing()) {
                                    inconsistencies.add("互斥冲突: " + sfp.getShortForm(cls)
                                            + " 与 " + sfp.getShortForm(dc) + " 声明互斥，但存在个体同时属于两者");
                                }
                            }
                        } catch (Exception ignored) {}
                    }
                }
            }

            // 推断超类
            Map<String, List<String>> inferredSuperClasses = new LinkedHashMap<>();
            for (OWLClass cls : owlOntology.getClassesInSignature()) {
                if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                try {
                    NodeSet<OWLClass> superClasses = reasoner.getSuperClasses(cls, false);
                    List<String> superClassNames = superClasses.entities()
                            .filter(c -> !c.isOWLThing())
                            .map(c -> sfp.getShortForm(c))
                            .sorted()
                            .collect(Collectors.toList());
                    if (!superClassNames.isEmpty()) {
                        inferredSuperClasses.put(sfp.getShortForm(cls), superClassNames);
                    }
                } catch (Exception ignored) {}
            }

            // 实例归属判断
            Map<String, List<String>> inferredIndividualTypes = new LinkedHashMap<>();
            Map<String, List<String>> classInstances = new LinkedHashMap<>();
            int totalIndividuals = 0;

            try {
                for (OWLNamedIndividual individual : owlOntology.getIndividualsInSignature()) {
                    totalIndividuals++;
                    try {
                        NodeSet<OWLClass> types = reasoner.getTypes(individual, false);
                        List<String> typeNames = types.entities()
                                .filter(c -> !c.isOWLThing())
                                .map(c -> sfp.getShortForm(c))
                                .sorted()
                                .collect(Collectors.toList());
                        if (!typeNames.isEmpty()) {
                            inferredIndividualTypes.put(sfp.getShortForm(individual), typeNames);
                        }
                    } catch (Exception ignored) {}
                }

                for (OWLClass cls : owlOntology.getClassesInSignature()) {
                    if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                    try {
                        NodeSet<OWLNamedIndividual> instances = reasoner.getInstances(cls, false);
                        List<String> instanceNames = instances.entities()
                                .map(i -> sfp.getShortForm(i))
                                .sorted()
                                .collect(Collectors.toList());
                        if (!instanceNames.isEmpty()) {
                            classInstances.put(sfp.getShortForm(cls), instanceNames);
                        }
                    } catch (Exception ignored) {}
                }
            } catch (Exception e) {
                log.warn("Pellet 实例推理部分失败: {}", e.getMessage());
            }

            // 属性与关系推导
            Map<String, List<String>> propertyCharacteristics = new LinkedHashMap<>();
            Map<String, String> inverseProperties = new LinkedHashMap<>();
            Map<String, List<String>> equivalentProperties = new LinkedHashMap<>();

            for (OWLObjectProperty prop : owlOntology.getObjectPropertiesInSignature()) {
                if (prop.isOWLTopObjectProperty() || prop.isOWLBottomObjectProperty()) continue;
                String propName = sfp.getShortForm(prop);
                List<String> characteristics = new ArrayList<>();

                try {
                    if (reasoner.isEntailed(df.getOWLFunctionalObjectPropertyAxiom(prop))) {
                        characteristics.add("函数性(Functional)");
                    }
                    if (reasoner.isEntailed(df.getOWLInverseFunctionalObjectPropertyAxiom(prop))) {
                        characteristics.add("反函数性(InverseFunctional)");
                    }
                    if (reasoner.isEntailed(df.getOWLTransitiveObjectPropertyAxiom(prop))) {
                        characteristics.add("传递性(Transitive)");
                    }
                    if (reasoner.isEntailed(df.getOWLSymmetricObjectPropertyAxiom(prop))) {
                        characteristics.add("对称性(Symmetric)");
                    }
                    if (reasoner.isEntailed(df.getOWLAsymmetricObjectPropertyAxiom(prop))) {
                        characteristics.add("非对称性(Asymmetric)");
                    }
                    if (reasoner.isEntailed(df.getOWLIrreflexiveObjectPropertyAxiom(prop))) {
                        characteristics.add("非自反性(Irreflexive)");
                    }
                    if (reasoner.isEntailed(df.getOWLReflexiveObjectPropertyAxiom(prop))) {
                        characteristics.add("自反性(Reflexive)");
                    }
                } catch (Exception e) {
                    log.debug("Pellet 属性特征检测失败 ({}): {}", propName, e.getMessage());
                }

                if (!characteristics.isEmpty()) {
                    propertyCharacteristics.put(propName, characteristics);
                }

                // 逆属性
                try {
                    Node<OWLObjectPropertyExpression> inverseProps = reasoner.getInverseObjectProperties(prop);
                    List<String> inverseNames = inverseProps.entities()
                            .filter(p -> !p.isOWLBottomObjectProperty())
                            .map(p -> p instanceof OWLObjectProperty ? sfp.getShortForm((OWLObjectProperty) p) : p.toString())
                            .sorted()
                            .collect(Collectors.toList());
                    if (!inverseNames.isEmpty()) {
                        inverseProperties.put(propName, String.join(", ", inverseNames));
                    }
                } catch (Exception ignored) {}

                // 等价属性
                try {
                    Node<OWLObjectPropertyExpression> equivProps = reasoner.getEquivalentObjectProperties(prop);
                    List<String> equivNames = equivProps.entities()
                            .filter(p -> !p.equals(prop) && !p.isOWLTopObjectProperty() && !p.isOWLBottomObjectProperty())
                            .map(p -> p instanceof OWLObjectProperty ? sfp.getShortForm((OWLObjectProperty) p) : p.toString())
                            .sorted()
                            .collect(Collectors.toList());
                    if (!equivNames.isEmpty()) {
                        equivalentProperties.put(propName, equivNames);
                    }
                } catch (Exception ignored) {}
            }

            int totalClasses = (int) owlOntology.classesInSignature().count();
            int totalObjProps = (int) owlOntology.objectPropertiesInSignature().count();
            int totalDataProps = (int) owlOntology.dataPropertiesInSignature().count();
            int totalAxioms = owlOntology.getAxiomCount();

            // ==================== 能力5: 数据属性推导 ====================
            Map<String, List<String>> inferredDataPropertyHierarchy = new LinkedHashMap<>();
            Map<String, List<String>> dataPropertyDomains = new LinkedHashMap<>();
            for (OWLDataProperty dp : owlOntology.getDataPropertiesInSignature()) {
                if (dp.isOWLTopDataProperty() || dp.isOWLBottomDataProperty()) continue;
                String dpName = sfp.getShortForm(dp);
                // 推断子数据属性
                try {
                    NodeSet<OWLDataProperty> subProps = reasoner.getSubDataProperties(dp, false);
                    List<String> subNames = subProps.entities()
                            .filter(p -> !p.isOWLBottomDataProperty() && !p.equals(dp))
                            .map(p -> sfp.getShortForm(p))
                            .sorted()
                            .collect(Collectors.toList());
                    if (!subNames.isEmpty()) {
                        inferredDataPropertyHierarchy.put(dpName, subNames);
                    }
                } catch (Exception ignored) {}
                // 数据属性的定义域
                try {
                    NodeSet<OWLClass> domainNodes = reasoner.getDataPropertyDomains(dp, false);
                    List<String> domainNames = domainNodes.entities()
                            .filter(c -> !c.isOWLThing() && !c.isOWLNothing())
                            .map(c -> sfp.getShortForm(c))
                            .sorted()
                            .collect(Collectors.toList());
                    if (!domainNames.isEmpty()) {
                        dataPropertyDomains.put(dpName, domainNames);
                    }
                } catch (Exception ignored) {}
            }

            // ==================== 能力6: SWRL 规则推导 ====================
            List<String> swrlRuleResults = new ArrayList<>();
            try {
                // 检查本体中是否包含 SWRL 规则（swrl:Imp 公理）
                var swrlAxioms = owlOntology.getAxioms(org.semanticweb.owlapi.model.AxiomType.SWRL_RULE);
                if (!swrlAxioms.isEmpty()) {
                    for (var rule : swrlAxioms) {
                        String ruleStr = rule.toString();
                        swrlRuleResults.add("SWRL 规则: " + (ruleStr.length() > 200 ? ruleStr.substring(0, 200) + "..." : ruleStr));
                    }
                    log.info("Pellet 检测到 {} 条 SWRL 规则", swrlAxioms.size());
                } else {
                    swrlRuleResults.add("当前本体未定义 SWRL 规则（swrl:Imp），如需规则推理请在 TTL 中声明 SWRL 规则");
                }
            } catch (Exception e) {
                log.debug("SWRL 规则检测失败: {}", e.getMessage());
                swrlRuleResults.add("SWRL 规则检测不支持或失败: " + e.getMessage());
            }

            return HermiTCheckResult.builder()
                    .consistent(consistent)
                    .unsatisfiableClasses(unsatisfiableClasses)
                    .inconsistencies(inconsistencies)
                    .inferredHierarchy(inferredHierarchy)
                    .inferredPropertyHierarchy(inferredPropertyHierarchy)
                    .equivalentClasses(equivalentClasses)
                    .disjointClasses(disjointClasses)
                    .inferredSuperClasses(inferredSuperClasses)
                    .totalIndividuals(totalIndividuals)
                    .inferredIndividualTypes(inferredIndividualTypes)
                    .classInstances(classInstances)
                    .propertyCharacteristics(propertyCharacteristics)
                    .inverseProperties(inverseProperties)
                    .equivalentProperties(equivalentProperties)
                    .inferredDataPropertyHierarchy(inferredDataPropertyHierarchy)
                    .dataPropertyDomains(dataPropertyDomains)
                    .swrlRuleResults(swrlRuleResults)
                    .totalClasses(totalClasses)
                    .totalObjectProperties(totalObjProps)
                    .totalDatatypeProperties(totalDataProps)
                    .totalAxioms(totalAxioms)
                    .reasonerName("Pellet")
                    .reasonerVersion("2.6.5")
                    .preparationTimeMs(prepTime)
                    .build();

        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Pellet 推理执行异常", e);
            throw new BusinessException("Pellet 推理失败: " + e.getMessage());
        }
    }

    // ==================== Jena TDB2: 持久化存储 & SPARQL ====================

    /**
     * 加载 TTL 文件到 TDB2 持久化存储（覆盖已有数据）
     */
    public void loadTtlFile(String ttlPath) {
        try {
            String ontologyId = Paths.get(ttlPath).getFileName().toString().replace(".ttl", "");
            loadTtlFile(ttlPath, ontologyId);
        } catch (Exception e) {
            throw new BusinessException("加载 TTL 文件失败: " + e.getMessage());
        }
    }

    /**
     * 加载 TTL 文件到 TDB2，指定 ontologyId
     */
    public void loadTtlFile(String ttlPath, String ontologyId) {
        try {
            // 校验 TTL 文件格式
            String content = Files.readString(Paths.get(ttlPath), StandardCharsets.UTF_8);
            String trimmed = content.trim();
            if (trimmed.isEmpty()) {
                throw new BusinessException("TTL 文件为空");
            }
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                throw new BusinessException("TTL 文件内容为 JSON 格式，非 Turtle 格式。请重新提取本体，确保 ttlContent 字段正确生成");
            }
            if (trimmed.startsWith("```")) {
                throw new BusinessException("TTL 文件包含 Markdown 代码块标记，请修正 TTL 内容");
            }

            // 先修复TTL语法（中文IRI、SWRL语法等），确保OWL API可正确解析
            content = TtlSyntaxFixer.fixAll(content);

            // 先读取 TTL 到临时内存模型
            Model tempModel = ModelFactory.createDefaultModel();
            tempModel.read(new StringReader(content), null, "TURTLE");

            // 写入 TDB2 命名模型（使用 Dataset 级事务）
            tdb2Dataset.begin(ReadWrite.WRITE);
            try {
                Model namedModel = tdb2Dataset.getNamedModel(ontologyId);
                namedModel.removeAll();
                namedModel.add(tempModel);
                log.info("TTL 文件已加载到 TDB2: ontologyId={}, 三元组数量: {}", ontologyId, namedModel.size());
                tdb2Dataset.commit();
            } finally {
                tdb2Dataset.end();
            }

            // 启动内嵌 Fuseki Server（共享同一个 TDB2 Dataset）
            if (fusekiEmbeddedEnabled) {
                startEmbeddedFuseki();
            }

            // 加载完成后触发 Pellet OWL-DL + SWRL 推理物化
            materializePelletInferences(ontologyId);
        } catch (Exception e) {
            throw new BusinessException("加载 TTL 文件到 TDB2 失败: " + e.getMessage());
        }
    }

    /**
     * 从 TTL 内容加载到 TDB2
     */
    public void loadTtlContent(String ttlContent, String ontologyId) {
        try {
            // 先修复TTL语法（中文IRI、SWRL语法等），确保OWL API可正确解析
            String fixedContent = TtlSyntaxFixer.fixAll(ttlContent);

            // 先读取到临时内存模型
            Model tempModel = ModelFactory.createDefaultModel();
            tempModel.read(new StringReader(fixedContent), null, "TURTLE");

            // 诊断：检查SWRL规则结构完整性
            long swrlImpCount = tempModel.listStatements(null, RDF.type, tempModel.createResource("http://www.w3.org/2003/11/swrl#Imp")).toList().size();
            long swrlBodyCount = tempModel.listStatements(null, tempModel.createProperty("http://www.w3.org/2003/11/swrl#body"), (RDFNode)null).toList().size();
            long swrlHeadCount = tempModel.listStatements(null, tempModel.createProperty("http://www.w3.org/2003/11/swrl#head"), (RDFNode)null).toList().size();
            long classAtomCount = tempModel.listStatements(null, RDF.type, tempModel.createResource("http://www.w3.org/2003/11/swrl#ClassAtom")).toList().size();
            long dataPropAtomCount = tempModel.listStatements(null, RDF.type, tempModel.createResource("http://www.w3.org/2003/11/swrl#DatavaluedPropertyAtom")).toList().size();
            long indPropAtomCount = tempModel.listStatements(null, RDF.type, tempModel.createResource("http://www.w3.org/2003/11/swrl#IndividualPropertyAtom")).toList().size();
            long builtinAtomCount = tempModel.listStatements(null, RDF.type, tempModel.createResource("http://www.w3.org/2003/11/swrl#BuiltinAtom")).toList().size();
            long namedIndCount = tempModel.listStatements(null, RDF.type, tempModel.createResource("http://www.w3.org/2002/07/owl#NamedIndividual")).toList().size();
            // 诊断：验证 RDF List 结构 — 检查 rdf:first/rdf:rest 链是否完整
            long rdfFirstCount = tempModel.listStatements(null, tempModel.createProperty("http://www.w3.org/1999/02/22-rdf-syntax-ns#first"), (RDFNode)null).toList().size();
            long rdfRestCount = tempModel.listStatements(null, tempModel.createProperty("http://www.w3.org/1999/02/22-rdf-syntax-ns#rest"), (RDFNode)null).toList().size();
            log.info("TTL加载诊断: ontologyId={}, SWRL: Imp={}, body={}, head={}, ClassAtom={}, DataPropAtom={}, IndPropAtom={}, BuiltinAtom={}, NamedInd={}, rdf:first={}, rdf:rest={}, 总三元组={}",
                    ontologyId, swrlImpCount, swrlBodyCount, swrlHeadCount, classAtomCount, dataPropAtomCount, indPropAtomCount, builtinAtomCount, namedIndCount, rdfFirstCount, rdfRestCount, tempModel.size());

            // 写入 TDB2 命名模型（使用 Dataset 级事务）
            tdb2Dataset.begin(ReadWrite.WRITE);
            try {
                Model namedModel = tdb2Dataset.getNamedModel(ontologyId);
                namedModel.removeAll();
                namedModel.add(tempModel);
                log.info("TTL 内容已加载到 TDB2: ontologyId={}, 三元组数量: {}", ontologyId, namedModel.size());
                tdb2Dataset.commit();
            } finally {
                tdb2Dataset.end();
            }

            // 启动内嵌 Fuseki Server（共享同一个 TDB2 Dataset）
            if (fusekiEmbeddedEnabled) {
                startEmbeddedFuseki();
            }

            // 加载完成后触发 Pellet OWL-DL + SWRL 推理物化
            materializePelletInferences(ontologyId);
        } catch (Exception e) {
            throw new BusinessException("加载 TTL 内容到 TDB2 失败: " + e.getMessage());
        }
    }

    /**
     * 获取 TDB2 中的命名模型
     */
    public Model getLoadedModel(String ontologyId) {
        tdb2Dataset.begin(ReadWrite.READ);
        try {
            Model model = tdb2Dataset.getNamedModel(ontologyId);
            // 判断是否为空模型（未加载任何数据）
            if (model.isEmpty()) {
                return null;
            }
            return model;
        } finally {
            tdb2Dataset.end();
        }
    }

    /**
     * 检查指定本体是否已在 TDB2 中加载
     */
    public boolean isModelLoaded(String ontologyId) {
        tdb2Dataset.begin(ReadWrite.READ);
        try {
            Model model = tdb2Dataset.getNamedModel(ontologyId);
            return model != null && !model.isEmpty();
        } finally {
            tdb2Dataset.end();
        }
    }

    /**
     * 获取 TDB2 中已加载的所有本体 ID 列表
     */
    public List<String> listLoadedModels() {
        List<String> models = new ArrayList<>();
        tdb2Dataset.begin(ReadWrite.READ);
        try {
            Iterator<String> names = tdb2Dataset.listNames();
            while (names.hasNext()) {
                models.add(names.next());
            }
        } finally {
            tdb2Dataset.end();
        }
        return models;
    }

    /**
     * 获取指定本体的三元组数量
     */
    public long getTripleCount(String ontologyId) {
        tdb2Dataset.begin(ReadWrite.READ);
        try {
            Model model = tdb2Dataset.getNamedModel(ontologyId);
            return model != null ? model.size() : 0;
        } finally {
            tdb2Dataset.end();
        }
    }

    /**
     * 统计 TDB2 中已实例化的 SWRL 规则总数
     * SWRL 规则以 swrl:Imp 类型存储
     */
    public long countSwrlRules() {
        tdb2Dataset.begin(ReadWrite.READ);
        try {
            long totalCount = 0;
            Iterator<String> names = tdb2Dataset.listNames();
            while (names.hasNext()) {
                String modelName = names.next();
                Model model = tdb2Dataset.getNamedModel(modelName);
                if (model != null && !model.isEmpty()) {
                    // 统计 swrl:Imp 类型的三元组数量（即 SWRL 规则数）
                    long count = model.listStatements(null, RDF.type,
                            model.createResource("http://www.w3.org/2003/11/swrl#Imp")).toList().size();
                    totalCount += count;
                }
            }
            log.debug("统计 TDB2 中已实例化的 SWRL 规则总数: {}", totalCount);
            return totalCount;
        } finally {
            tdb2Dataset.end();
        }
    }

    /**
     * 在事务中执行查询操作
     * 解决 TDB2 需要在事务中访问 Model 的问题
     *
     * @param ontologyId 本体 ID
     * @param operation  要执行的操作（接收 Model，返回结果）
     * @param <T>        返回类型
     * @return 操作结果
     */
    public <T> T executeInTransaction(String ontologyId, Function<Model, T> operation) {
        tdb2Dataset.begin(ReadWrite.READ);
        try {
            Model model = tdb2Dataset.getNamedModel(ontologyId);
            if (model == null || model.isEmpty()) {
                return null;
            }
            return operation.apply(model);
        } finally {
            tdb2Dataset.end();
        }
    }

    /**
     * 检查模型是否存在且非空
     */
    public boolean hasModel(String ontologyId) {
        tdb2Dataset.begin(ReadWrite.READ);
        try {
            Model model = tdb2Dataset.getNamedModel(ontologyId);
            return model != null && !model.isEmpty();
        } finally {
            tdb2Dataset.end();
        }
    }

    /**
     * 从 TDB2 中删除指定本体的数据
     */
    public void deleteModel(String ontologyId) {
        try {
            tdb2Dataset.begin(ReadWrite.WRITE);
            try {
                Model model = tdb2Dataset.getNamedModel(ontologyId);
                long oldSize = model.size();
                tdb2Dataset.removeNamedModel(ontologyId);
                tdb2Dataset.commit();
                log.info("已从 TDB2 删除本体: ontologyId={}, 旧三元组数: {}", ontologyId, oldSize);
            } finally {
                tdb2Dataset.end();
            }

            // 启动内嵌 Fuseki Server（共享同一个 TDB2 Dataset）
            if (fusekiEmbeddedEnabled) {
                startEmbeddedFuseki();
            }

            // 清除推理物化缓存
            pelletMaterialized.remove(ontologyId);
        } catch (Exception e) {
            log.warn("从 TDB2 删除本体失败: ontologyId={}, error={}", ontologyId, e.getMessage());
        }
        pelletMaterialized.remove(ontologyId);
    }

    // ==================== Pellet OWL-DL + SWRL 推理物化 ====================

    private static final String PELLET_INFERRED_GRAPH_URI = "http://ontomind.com/inferred";

    /**
     * 使用 Pellet 执行 OWL-DL + SWRL 推理，并将推断三元组物化到 TDB2。
     * 物化的三元组存储在独立命名图（避免与原始数据混淆），
     * SPARQL 查询时自动合并原始图 + 推断图。
     *
     * @param ontologyId 本体 ID
     */
    public void materializePelletInferences(String ontologyId) {
        long start = System.currentTimeMillis();
        log.info("[Pellet] 开始推理物化: ontologyId={}", ontologyId);
        try {
            // 1. 从 TDB2 读取原始模型，在事务内完成 write（TDB2 要求事务内访问）
            tdb2Dataset.begin(ReadWrite.READ);
            String turtleString;
            int baseTripleCount;
            try {
                Model baseModel = tdb2Dataset.getNamedModel(ontologyId);
                if (baseModel.isEmpty()) {
                    log.warn("[Pellet] 本体为空，跳过推理: {}", ontologyId);
                    tdb2Dataset.end();
                    return;
                }
                baseTripleCount = (int) baseModel.size();
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                baseModel.write(baos, "TURTLE");
                turtleString = baos.toString("UTF-8");
            } finally {
                tdb2Dataset.end();
            }

            // 2. 将 Jena Model 转换为 OWLOntology（通过 RDF/Turtle 字符串中转）
            OWLOntologyManager owlManager = OWLManager.createOWLOntologyManager();
            OWLOntology owlOntology = owlManager.loadOntologyFromOntologyDocument(
                    new ByteArrayInputStream(turtleString.getBytes("UTF-8")));

            // 3. 使用 Pellet 执行完整 OWL-DL + SWRL 推理
            OWLReasonerFactory pelletFactory = new PelletReasonerFactory();
            OWLReasoner reasoner = pelletFactory.createReasoner(owlOntology);
            reasoner.precomputeInferences(
                    InferenceType.CLASS_HIERARCHY,
                    InferenceType.OBJECT_PROPERTY_HIERARCHY,
                    InferenceType.DATA_PROPERTY_HIERARCHY);

            if (!reasoner.isConsistent()) {
                log.warn("[Pellet] 本体不一致，跳过推理物化: {}", ontologyId);
                pelletMaterialized.put(ontologyId, true);
                return;
            }

            // 4. 提取推断三元组到 Jena Model
            Model inferredModel = ModelFactory.createDefaultModel();
            String rdfType = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";
            int inferredCount = 0;

            // 4a. 推断的类型声明（rdf:type）— 包括 SWRL 规则产生的推断
            for (OWLNamedIndividual individual : owlOntology.getIndividualsInSignature()) {
                NodeSet<OWLClass> typeNodes = reasoner.getTypes(individual, false);
                for (OWLClass cls : typeNodes.entities().collect(Collectors.toList())) {
                    // 跳过 owl:Thing 和 owl:Nothing
                    if (cls.isOWLThing() || cls.isOWLNothing()) continue;
                    // 检查是否为显式声明（已在原始 TTL 中）
                    boolean isExplicit = owlOntology.getClassAssertionAxioms(individual).stream()
                            .anyMatch(ax -> ax.getClassExpression().isOWLClass()
                                    && ax.getClassExpression().asOWLClass().equals(cls));
                    if (!isExplicit) {
                        Resource s = ResourceFactory.createResource(individual.getIRI().toString());
                        Property p = ResourceFactory.createProperty(rdfType);
                        Resource o = ResourceFactory.createResource(cls.getIRI().toString());
                        inferredModel.add(s, p, o);
                        inferredCount++;
                    }
                }
            }

            // 4b. 推断的对象属性值（SWRL 规则产生的属性断言）
            for (OWLObjectProperty prop : owlOntology.getObjectPropertiesInSignature()) {
                for (OWLNamedIndividual individual : owlOntology.getIndividualsInSignature()) {
                    NodeSet<OWLNamedIndividual> valueNodes = reasoner.getObjectPropertyValues(individual, prop);
                    for (OWLNamedIndividual value : valueNodes.entities().collect(Collectors.toList())) {
                        // 检查是否为显式声明
                        boolean isExplicit = owlOntology.getObjectPropertyAssertionAxioms(individual).stream()
                                .anyMatch(ax -> ax.getProperty().equals(prop) && ax.getObject().equals(value));
                        if (!isExplicit) {
                            Resource s = ResourceFactory.createResource(individual.getIRI().toString());
                            Property p = ResourceFactory.createProperty(prop.getIRI().toString());
                            Resource o = ResourceFactory.createResource(value.getIRI().toString());
                            inferredModel.add(s, p, o);
                            inferredCount++;
                        }
                    }
                }
            }

            // 4c. 推断的数据属性值（SWRL 规则产生的数据属性断言）
            for (OWLDataProperty prop : owlOntology.getDataPropertiesInSignature()) {
                for (OWLNamedIndividual individual : owlOntology.getIndividualsInSignature()) {
                    Set<OWLLiteral> values = reasoner.getDataPropertyValues(individual, prop);
                    for (OWLLiteral value : values) {
                        boolean isExplicit = owlOntology.getDataPropertyAssertionAxioms(individual).stream()
                                .anyMatch(ax -> ax.getProperty().equals(prop) && ax.getObject().equals(value));
                        if (!isExplicit) {
                            Resource s = ResourceFactory.createResource(individual.getIRI().toString());
                            Property p = ResourceFactory.createProperty(prop.getIRI().toString());
                            Literal o = ResourceFactory.createTypedLiteral(value.getLiteral());
                            inferredModel.add(s, p, o);
                            inferredCount++;
                        }
                    }
                }
            }

            // 5. 将推断三元组写入 TDB2（存储在专用命名图中）
            tdb2Dataset.begin(ReadWrite.WRITE);
            try {
                Model namedModel = tdb2Dataset.getNamedModel(ontologyId);
                namedModel.add(inferredModel);
                tdb2Dataset.commit();
            } finally {
                tdb2Dataset.end();
            }

            pelletMaterialized.put(ontologyId, true);
            long elapsed = System.currentTimeMillis() - start;
            log.info("[Pellet] 推理物化完成: ontologyId={}, 推断三元组数={}, 耗时={}ms", ontologyId, inferredCount, elapsed);
        } catch (Exception e) {
            log.error("[Pellet] 推理物化失败: ontologyId={}, error={}", ontologyId, e.getMessage(), e);
            // 推理失败不影响正常查询，标记为已处理避免反复重试
            pelletMaterialized.put(ontologyId, true);
        }
    }

    /**
     * 清除已物化的推断三元组并重建（TTL 重新加载时调用）
     */
    public void clearAndRematerialize(String ontologyId) {
        pelletMaterialized.remove(ontologyId);
        materializePelletInferences(ontologyId);
    }

    /**
     * 执行 SPARQL 查询（基于 TDB2 + Pellet 推理物化）
     * 推断三元组已通过 materializePelletInferences 物化到 TDB2，此处直接查询即可。
     */
    public SparqlQueryResult executeSparqlQuery(Model model, String sparqlQuery) {
        try {
            String enrichedQuery = ensureSparqlPrefixes(sparqlQuery);
            log.debug("执行SPARQL查询 (TDB2 + Pellet物化): {}", enrichedQuery.substring(0, Math.min(200, enrichedQuery.length())));

            Query query = QueryFactory.create(enrichedQuery);
            try (QueryExecution qexec = QueryExecutionFactory.create(query, model)) {
                ResultSet results = qexec.execSelect();

                List<Map<String, String>> resultList = new ArrayList<>();
                List<String> variables = results.getResultVars();

                while (results.hasNext()) {
                    QuerySolution solution = results.next();
                    Map<String, String> row = new HashMap<>();
                    for (String var : variables) {
                        org.apache.jena.rdf.model.RDFNode node = solution.get(var);
                        if (node == null) {
                            row.put(var, null);
                        } else if (node.isURIResource()) {
                            row.put(var, node.asResource().getURI());
                        } else if (node.isLiteral()) {
                            row.put(var, node.asLiteral().getString());
                        } else if (node.isAnon()) {
                            row.put(var, node.asResource().getId().getLabelString());
                        } else {
                            row.put(var, node.toString());
                        }
                    }
                    resultList.add(row);
                }

                return SparqlQueryResult.builder()
                        .success(true)
                        .variables(variables)
                        .results(resultList)
                        .resultCount(resultList.size())
                        .build();
            }
        } catch (Exception e) {
            log.error("SPARQL查询执行失败", e);
            return SparqlQueryResult.builder()
                    .success(false)
                    .errorMessage(e.getMessage())
                    .build();
        }
    }

    /**
     * 执行 SPARQL 查询（按 ontologyId 从 TDB2 查找模型）
     * 首次查询时自动触发 Pellet 推理物化
     */
    public SparqlQueryResult executeSparqlQuery(String ontologyId, String sparqlQuery) {
        // 首次查询时自动触发 Pellet 推理物化（后续查询直接使用物化结果）
        if (!pelletMaterialized.containsKey(ontologyId)) {
            materializePelletInferences(ontologyId);
        }

        tdb2Dataset.begin(ReadWrite.READ);
        try {
            Model model = tdb2Dataset.getNamedModel(ontologyId);
            if (model.isEmpty()) {
                return SparqlQueryResult.builder()
                        .success(false)
                        .errorMessage("本体未加载到 TDB2: " + ontologyId)
                        .build();
            }
            return executeSparqlQuery(model, sparqlQuery);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("SPARQL查询执行失败", e);
            return SparqlQueryResult.builder()
                    .success(false)
                    .errorMessage("SPARQL查询失败: " + e.getMessage())
                    .build();
        } finally {
            tdb2Dataset.end();
        }
    }

    // ==================== SPARQL 前缀自动注入 ====================

    private static final Map<String, String> STANDARD_SPARQL_PREFIXES = new LinkedHashMap<>();
    static {
        STANDARD_SPARQL_PREFIXES.put("owl", "http://www.w3.org/2002/07/owl#");
        STANDARD_SPARQL_PREFIXES.put("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        STANDARD_SPARQL_PREFIXES.put("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
        STANDARD_SPARQL_PREFIXES.put("xsd", "http://www.w3.org/2001/XMLSchema#");
        STANDARD_SPARQL_PREFIXES.put("swrl", "http://www.w3.org/2003/11/swrl#");
        STANDARD_SPARQL_PREFIXES.put("swrlb", "http://www.w3.org/2003/11/swrlb#");
        STANDARD_SPARQL_PREFIXES.put("dc", "http://purl.org/dc/elements/1.1/");
        STANDARD_SPARQL_PREFIXES.put("dcterms", "http://purl.org/dc/terms/");
        STANDARD_SPARQL_PREFIXES.put("foaf", "http://xmlns.com/foaf/0.1/");
        STANDARD_SPARQL_PREFIXES.put("skos", "http://www.w3.org/2004/02/skos/core#");
    }

    private static final Pattern PREFIX_PATTERN = Pattern.compile("PREFIX\\s+(\\w+)\\s*:\\s*<[^>]+>", Pattern.CASE_INSENSITIVE);

    /**
     * 自动为 SPARQL 查询注入缺失的标准前缀声明。
     * 仅在查询中实际使用了对应前缀但未声明时才注入。
     */
    private String ensureSparqlPrefixes(String sparqlQuery) {
        // 收集已声明的前缀
        Set<String> declaredPrefixes = new HashSet<>();
        Matcher matcher = PREFIX_PATTERN.matcher(sparqlQuery);
        while (matcher.find()) {
            declaredPrefixes.add(matcher.group(1).toLowerCase());
        }

        // 找出查询中实际使用但未声明的前缀
        // 匹配查询正文中 word:localName 形式的前缀引用（排除已声明的）
        StringBuilder prefixBlock = new StringBuilder();
        for (Map.Entry<String, String> entry : STANDARD_SPARQL_PREFIXES.entrySet()) {
            String prefix = entry.getKey();
            if (!declaredPrefixes.contains(prefix.toLowerCase())) {
                // 检查查询正文（去掉已有PREFIX行）是否使用了该前缀
                String body = PREFIX_PATTERN.matcher(sparqlQuery).replaceAll("").trim();
                // 匹配 prefix: 后跟字母/下划线/数字，排除字符串内的
                if (body.matches("(?s).*\\b" + Pattern.quote(prefix) + "\\s*:\\s*\\w+.*")) {
                    prefixBlock.append("PREFIX ").append(prefix).append(": <").append(entry.getValue()).append(">\n");
                }
            }
        }

        if (prefixBlock.length() > 0) {
            log.debug("自动注入SPARQL前缀:\n{}", prefixBlock);
            return prefixBlock.toString() + "\n" + sparqlQuery;
        }
        return sparqlQuery;
    }

    // ==================== 结果 DTO ====================

    @Data
    @Builder
    public static class HermiTCheckResult {
        private boolean consistent;
        private List<String> inconsistencies;
        private List<String> unsatisfiableClasses;
        private Map<String, List<String>> inferredHierarchy;
        private Map<String, List<String>> inferredPropertyHierarchy;
        private int totalClasses;
        private int totalObjectProperties;
        private int totalDatatypeProperties;
        private int totalAxioms;
        private String reasonerName;
        private String reasonerVersion;
        private long preparationTimeMs;
        // 能力1增强: 本体一致性检测 — 等价类、互斥类
        private Map<String, List<String>> equivalentClasses;
        private Map<String, List<String>> disjointClasses;
        // 能力2增强: 类层级关系推理 — 推断超类
        private Map<String, List<String>> inferredSuperClasses;
        // 能力3: 实例归属判断
        private int totalIndividuals;
        private Map<String, List<String>> inferredIndividualTypes;
        private Map<String, List<String>> classInstances;
        // 能力4: 属性与关系推导
        private Map<String, List<String>> propertyCharacteristics;
        private Map<String, String> inverseProperties;
        private Map<String, List<String>> equivalentProperties;
        // 能力5: 数据属性推导
        private Map<String, List<String>> inferredDataPropertyHierarchy;
        private Map<String, List<String>> dataPropertyDomains;
        // 能力6: SWRL 规则推导
        private List<String> swrlRuleResults;
    }

    @Data
    @Builder
    public static class SparqlQueryResult {
        private boolean success;
        private List<String> variables;
        private List<Map<String, String>> results;
        private int resultCount;
        private String errorMessage;
    }

    // ==================== 辅助方法 ====================

    /**
     * 将短格式的 XSD 类型名（如 "xsd:string"）展开为完整 URI（如 "http://www.w3.org/2001/XMLSchema#string"）。
     * 如果输入已经是完整 URI 或无法识别的短格式，则原样返回。
     */
    private static String expandXsdTypeUri(String typeUri) {
        if (typeUri == null || typeUri.isBlank()) return typeUri;
        // 已经是完整 URI
        if (typeUri.startsWith("http://") || typeUri.startsWith("https://")) return typeUri;
        // 常见前缀映射
        Map<String, String> prefixMap = Map.of(
                "xsd:", "http://www.w3.org/2001/XMLSchema#",
                "owl:", "http://www.w3.org/2002/07/owl#",
                "rdf:", "http://www.w3.org/1999/02/22-rdf-syntax-ns#",
                "rdfs:", "http://www.w3.org/2000/01/rdf-schema#"
        );
        for (Map.Entry<String, String> entry : prefixMap.entrySet()) {
            if (typeUri.startsWith(entry.getKey())) {
                return entry.getValue() + typeUri.substring(entry.getKey().length());
            }
        }
        // 无前缀的常见 XSD 类型名（如 "string", "integer", "decimal" 等）
        Set<String> xsdTypes = Set.of("string", "integer", "int", "decimal", "float", "double",
                "boolean", "date", "dateTime", "time", "anyURI", "byte", "short", "long",
                "nonNegativeInteger", "positiveInteger", "nonPositiveInteger", "negativeInteger",
                "unsignedInt", "unsignedLong", "unsignedShort", "unsignedByte");
        String localName = typeUri.contains(":") ? typeUri.substring(typeUri.lastIndexOf(':') + 1) : typeUri;
        if (xsdTypes.contains(localName)) {
            return "http://www.w3.org/2001/XMLSchema#" + localName;
        }
        return typeUri;
    }
}
