package com.ontomind.query;

import org.apache.jena.query.*;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.tdb2.TDB2Factory;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.junit.jupiter.api.*;

import java.io.File;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Jena TDB2 SPARQL 查询集成测试
 *
 * 验证:
 * 1. TDB2 Dataset 创建与命名模型读写
 * 2. SPARQL SELECT 查询正确执行
 * 3. SPARQL CONSTRUCT / ASK / DESCRIBE 查询
 * 4. 空模型 / 不存在的 ontologyId 的错误处理
 * 5. TDB2 持久化验证
 * 6. 错误 SPARQL 语法的异常处理
 */
class JenaSparqlQueryTest {

    private static final String OWL_CLASS = "http://www.w3.org/2002/07/owl#Class";
    private static final String OWL_OBJ_PROP = "http://www.w3.org/2002/07/owl#ObjectProperty";
    private static final String OWL_DT_PROP = "http://www.w3.org/2002/07/owl#DatatypeProperty";

    private static Dataset dataset;
    private static String storagePath;

    @BeforeAll
    static void setUp() throws Exception {
        storagePath = Files.createTempDirectory("tdb2-test-").toString();
        dataset = TDB2Factory.connectDataset(storagePath);
    }

    @AfterAll
    static void tearDown() {
        if (dataset != null) {
            dataset.close();
        }
        deleteRecursive(new File(storagePath));
    }

    private static void deleteRecursive(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursive(child);
                }
            }
        }
        file.delete();
    }

    /**
     * 测试 1: TDB2 基础操作 - 写入三元组并执行 SPARQL SELECT 查询
     */
    @Test
    void testTdb2_WriteAndSparqlSelect() {
        String ontologyId = "onto-1";

        // 写入测试数据
        dataset.begin(ReadWrite.WRITE);
        try {
            Model model = dataset.getNamedModel(ontologyId);
            model.createResource("http://example.org/Person")
                 .addProperty(RDF.type, model.createResource(OWL_CLASS))
                 .addProperty(RDFS.label, "人");

            model.createResource("http://example.org/Company")
                 .addProperty(RDF.type, model.createResource(OWL_CLASS))
                 .addProperty(RDFS.label, "公司");

            model.createResource("http://example.org/worksFor")
                 .addProperty(RDF.type, model.createResource(OWL_OBJ_PROP))
                 .addProperty(RDFS.label, "就职于")
                 .addProperty(RDFS.domain, model.createResource("http://example.org/Person"))
                 .addProperty(RDFS.range, model.createResource("http://example.org/Company"));

            dataset.commit();
        } finally {
            dataset.end();
        }

        // 执行 SPARQL SELECT 查询
        dataset.begin(ReadWrite.READ);
        try {
            Model model = dataset.getNamedModel(ontologyId);
            String sparql = "SELECT ?class ?label WHERE { ?class a <http://www.w3.org/2002/07/owl#Class> . ?class <http://www.w3.org/2000/01/rdf-schema#label> ?label }";
            Query query = QueryFactory.create(sparql);

            try (QueryExecution qexec = QueryExecutionFactory.create(query, model)) {
                ResultSet results = qexec.execSelect();
                java.util.List<String> vars = results.getResultVars();
                assertEquals(2, vars.size());
                assertTrue(vars.contains("class"));
                assertTrue(vars.contains("label"));

                int count = 0;
                while (results.hasNext()) {
                    QuerySolution sol = results.next();
                    assertNotNull(sol.getResource("class"));
                    assertNotNull(sol.getLiteral("label"));
                    count++;
                }
                assertEquals(2, count); // Person 和 Company 两个类
            }
        } finally {
            dataset.end();
        }
    }

    /**
     * 测试 2: 查询不存在的 ontologyId - 应返回空模型
     */
    @Test
    void testSparqlQuery_NonExistentOntology() {
        String ontologyId = "non-existent-onto";

        dataset.begin(ReadWrite.READ);
        try {
            Model model = dataset.getNamedModel(ontologyId);
            assertTrue(model.isEmpty(), "不存在的 ontologyId 应返回空模型");

            String sparql = "SELECT ?s WHERE { ?s ?p ?o } LIMIT 1";
            Query query = QueryFactory.create(sparql);
            try (QueryExecution qexec = QueryExecutionFactory.create(query, model)) {
                ResultSet results = qexec.execSelect();
                assertFalse(results.hasNext(), "空模型不应有任何查询结果");
            }
        } finally {
            dataset.end();
        }
    }

    /**
     * 测试 3: SPARQL ASK 查询
     */
    @Test
    void testSparqlAsk() {
        String ontologyId = "onto-ask";

        dataset.begin(ReadWrite.WRITE);
        try {
            Model model = dataset.getNamedModel(ontologyId);
            model.createResource("http://example.org/Alice")
                 .addProperty(RDF.type, model.createResource("http://example.org/Person"));
            dataset.commit();
        } finally {
            dataset.end();
        }

        dataset.begin(ReadWrite.READ);
        try {
            Model model = dataset.getNamedModel(ontologyId);

            String sparql = "ASK { <http://example.org/Alice> a <http://example.org/Person> }";
            Query query = QueryFactory.create(sparql);
            try (QueryExecution qexec = QueryExecutionFactory.create(query, model)) {
                assertTrue(qexec.execAsk(), "Alice 应该是 Person 类型");
            }

            String sparql2 = "ASK { <http://example.org/Alice> a <http://example.org/Company> }";
            Query query2 = QueryFactory.create(sparql2);
            try (QueryExecution qexec = QueryExecutionFactory.create(query2, model)) {
                assertFalse(qexec.execAsk(), "Alice 不应该是 Company 类型");
            }
        } finally {
            dataset.end();
        }
    }

    /**
     * 测试 4: SPARQL CONSTRUCT 查询
     */
    @Test
    void testSparqlConstruct() {
        String ontologyId = "onto-construct";

        dataset.begin(ReadWrite.WRITE);
        try {
            Model model = dataset.getNamedModel(ontologyId);
            model.createResource("http://example.org/Bob")
                 .addProperty(RDF.type, model.createResource("http://example.org/Person"))
                 .addProperty(RDFS.label, "Bob");
            dataset.commit();
        } finally {
            dataset.end();
        }

        dataset.begin(ReadWrite.READ);
        try {
            Model model = dataset.getNamedModel(ontologyId);
            String sparql = "CONSTRUCT { ?person <http://example.org/isPerson> true } WHERE { ?person a <http://example.org/Person> }";
            Query query = QueryFactory.create(sparql);
            try (QueryExecution qexec = QueryExecutionFactory.create(query, model)) {
                Model resultModel = qexec.execConstruct();
                assertFalse(resultModel.isEmpty(), "CONSTRUCT 结果不应为空");
            }
        } finally {
            dataset.end();
        }
    }

    /**
     * 测试 5: SPARQL DESCRIBE 查询
     */
    @Test
    void testSparqlDescribe() {
        String ontologyId = "onto-describe";

        dataset.begin(ReadWrite.WRITE);
        try {
            Model model = dataset.getNamedModel(ontologyId);
            model.createResource("http://example.org/Entity")
                 .addProperty(RDF.type, model.createResource(OWL_CLASS))
                 .addProperty(RDFS.label, "实体");
            dataset.commit();
        } finally {
            dataset.end();
        }

        dataset.begin(ReadWrite.READ);
        try {
            Model model = dataset.getNamedModel(ontologyId);
            String sparql = "DESCRIBE <http://example.org/Entity>";
            Query query = QueryFactory.create(sparql);
            try (QueryExecution qexec = QueryExecutionFactory.create(query, model)) {
                Model resultModel = qexec.execDescribe();
                assertFalse(resultModel.isEmpty(), "DESCRIBE 结果不应为空");
            }
        } finally {
            dataset.end();
        }
    }

    /**
     * 测试 6: 模拟 ReasoningService.executeSparqlQuery 完整流程
     * 按 ontologyId 获取命名模型 -> 写入数据 -> 执行多种 SPARQL 查询
     */
    @Test
    void testFullQueryFlow_LikeReasoningService() {
        String ontologyId = "onto-flow-test";

        // 1. 写入模拟本体数据
        dataset.begin(ReadWrite.WRITE);
        try {
            Model model = dataset.getNamedModel(ontologyId);

            model.createResource("http://ontomind.org/ontology#信贷产品")
                 .addProperty(RDF.type, model.createResource(OWL_CLASS))
                 .addProperty(RDFS.label, "信贷产品");

            model.createResource("http://ontomind.org/ontology#贷款人")
                 .addProperty(RDF.type, model.createResource(OWL_CLASS))
                 .addProperty(RDFS.label, "贷款人");

            model.createResource("http://ontomind.org/ontology#申请金额")
                 .addProperty(RDF.type, model.createResource(OWL_DT_PROP))
                 .addProperty(RDFS.label, "申请金额")
                 .addProperty(RDFS.domain, model.createResource("http://ontomind.org/ontology#信贷产品"))
                 .addProperty(RDFS.range, model.createResource("http://www.w3.org/2001/XMLSchema#decimal"));

            model.createResource("http://ontomind.org/data#张三")
                 .addProperty(RDF.type, model.createResource("http://ontomind.org/ontology#贷款人"))
                 .addProperty(RDFS.label, "张三");

            model.createResource("http://ontomind.org/data#小微贷款A")
                 .addProperty(RDF.type, model.createResource("http://ontomind.org/ontology#信贷产品"))
                 .addProperty(RDFS.label, "小微贷款A")
                 .addProperty(model.createProperty("http://ontomind.org/ontology#申请金额"),
                         model.createTypedLiteral(50000));

            dataset.commit();
        } finally {
            dataset.end();
        }

        // 2. 执行查询
        dataset.begin(ReadWrite.READ);
        try {
            Model model = dataset.getNamedModel(ontologyId);
            assertFalse(model.isEmpty(), "模型不应为空");

            // 查询所有 OWL 类
            String sparql1 = "SELECT ?class ?label WHERE { ?class a <http://www.w3.org/2002/07/owl#Class> . OPTIONAL { ?class <http://www.w3.org/2000/01/rdf-schema#label> ?label } }";
            Query query1 = QueryFactory.create(sparql1);
            try (QueryExecution qexec = QueryExecutionFactory.create(query1, model)) {
                ResultSet results = qexec.execSelect();
                int classCount = 0;
                while (results.hasNext()) {
                    results.next();
                    classCount++;
                }
                assertEquals(2, classCount, "应有 2 个 OWL 类");
            }

            // 查询实例及其属性值
            String sparql2 = "SELECT ?inst ?label ?amount WHERE { ?inst a <http://ontomind.org/ontology#信贷产品> . ?inst <http://www.w3.org/2000/01/rdf-schema#label> ?label . OPTIONAL { ?inst <http://ontomind.org/ontology#申请金额> ?amount } }";
            Query query2 = QueryFactory.create(sparql2);
            try (QueryExecution qexec = QueryExecutionFactory.create(query2, model)) {
                ResultSet results = qexec.execSelect();
                assertTrue(results.hasNext(), "应有信贷产品实例");
                QuerySolution sol = results.next();
                assertNotNull(sol.getResource("inst"));
                assertNotNull(sol.getLiteral("label"));
                assertNotNull(sol.get("amount"));
            }

            // 全局查询带 LIMIT
            String sparql3 = "SELECT ?s ?p ?o WHERE { ?s ?p ?o } LIMIT 5";
            Query query3 = QueryFactory.create(sparql3);
            try (QueryExecution qexec = QueryExecutionFactory.create(query3, model)) {
                ResultSet results = qexec.execSelect();
                assertTrue(results.hasNext());
                java.util.List<String> vars = results.getResultVars();
                assertEquals(3, vars.size());
            }
        } finally {
            dataset.end();
        }
    }

    /**
     * 测试 7: TDB2 持久化 - 关闭后重新打开，数据仍然存在
     */
    @Test
    void testTdb2_Persistence() throws Exception {
        String storagePath2 = Files.createTempDirectory("tdb2-persist-test-").toString();
        String ontologyId = "onto-persist";

        Dataset ds1 = TDB2Factory.connectDataset(storagePath2);
        ds1.begin(ReadWrite.WRITE);
        try {
            Model model = ds1.getNamedModel(ontologyId);
            model.createResource("http://example.org/PersistentClass")
                 .addProperty(RDF.type, model.createResource(OWL_CLASS))
                 .addProperty(RDFS.label, "持久化测试类");
            ds1.commit();
        } finally {
            ds1.end();
        }
        ds1.close();

        Dataset ds2 = TDB2Factory.connectDataset(storagePath2);
        ds2.begin(ReadWrite.READ);
        try {
            Model model = ds2.getNamedModel(ontologyId);
            assertFalse(model.isEmpty(), "重新打开后模型不应为空");

            String sparql = "SELECT ?label WHERE { <http://example.org/PersistentClass> <http://www.w3.org/2000/01/rdf-schema#label> ?label }";
            Query query = QueryFactory.create(sparql);
            try (QueryExecution qexec = QueryExecutionFactory.create(query, model)) {
                ResultSet results = qexec.execSelect();
                assertTrue(results.hasNext());
                assertEquals("持久化测试类", results.next().getLiteral("label").getString());
            }
        } finally {
            ds2.end();
        }
        ds2.close();

        deleteRecursive(new File(storagePath2));
    }

    /**
     * 测试 8: 错误的 SPARQL 语法应抛出异常
     */
    @Test
    void testSparqlSyntaxError() {
        String badSparql = "SELEC ?x WHERE { ?x ?y ?z }";
        assertThrows(QueryException.class, () -> QueryFactory.create(badSparql));
    }
}
