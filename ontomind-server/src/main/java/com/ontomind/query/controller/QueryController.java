package com.ontomind.query.controller;

import com.ontomind.common.response.Result;
import com.ontomind.instantiation.model.InstantiationTask;
import com.ontomind.instantiation.repository.InstantiationTaskRepository;
import com.ontomind.ontology.service.reasoning.ReasoningService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 查询控制器
 * 支持 SPARQL 查询和自然语言查询
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/query")
@RequiredArgsConstructor
@Tag(name = "知识查询", description = "SPARQL 查询和自然语言查询")
public class QueryController {

    private final ReasoningService reasoningService;
    private final InstantiationTaskRepository instantiationTaskRepository;

    /**
     * SPARQL 查询（通过路径指定 Jena 模型名称）
     * URL: /api/v1/query/{jenaModelName}
     * jenaModelName 格式: inst_{ontologyId}_v{version}
     */
    @PostMapping("/{jenaModelName}")
    @Operation(summary = "SPARQL 查询（按模型）", description = "通过 Jena 模型名称执行 SPARQL 查询，模型名称格式为 inst_{ontologyId}_v{version}")
    public Result<Map<String, Object>> sparqlQueryByModel(
            @PathVariable String jenaModelName,
            @RequestBody Map<String, String> request) {
        String query = request.get("query");

        log.info("执行 SPARQL 查询（按模型）, 模型: {}, 查询: {}", jenaModelName, query);

        if (query == null || query.isBlank()) {
            return Result.error("query 不能为空");
        }

        ReasoningService.SparqlQueryResult queryResult = reasoningService.executeSparqlQuery(jenaModelName, query);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ontologyId", jenaModelName);
        result.put("queryType", "sparql");
        result.put("status", queryResult.isSuccess() ? "success" : "error");
        result.put("variables", queryResult.getVariables());
        result.put("bindings", queryResult.getResults());
        result.put("totalCount", queryResult.getResultCount());

        if (!queryResult.isSuccess()) {
            result.put("errorMessage", queryResult.getErrorMessage());
        }

        return Result.success(result);
    }

    /**
     * SPARQL 查询（通过 TDB2 持久化存储执行，body 中传 ontologyId）
     */
    @PostMapping("/sparql")
    @Operation(summary = "SPARQL 查询", description = "执行 SPARQL 查询语句，返回查询结果")
    public Result<Map<String, Object>> sparqlQuery(@RequestBody Map<String, String> request) {
        String query = request.get("query");
        String ontologyId = request.get("ontologyId");

        log.info("执行 SPARQL 查询, 本体: {}, 查询: {}", ontologyId, query);

        if (ontologyId == null || ontologyId.isBlank()) {
            return Result.error("ontologyId 不能为空");
        }
        if (query == null || query.isBlank()) {
            return Result.error("query 不能为空");
        }

        // 先尝试用 ontologyId 直接查询
        ReasoningService.SparqlQueryResult queryResult = reasoningService.executeSparqlQuery(ontologyId, query);

        // 如果本体未加载，尝试通过实例化任务找到对应的 TDB2 模型
        if (!queryResult.isSuccess() && queryResult.getErrorMessage() != null
                && queryResult.getErrorMessage().contains("本体未加载到 TDB2")) {
            log.info("本体 {} 未直接加载到 TDB2，尝试查找关联的实例化任务...", ontologyId);

            // 尝试作为 taskId 查找（API服务页面传的是 taskId）
            Optional<InstantiationTask> byId = instantiationTaskRepository.findById(ontologyId);
            if (byId.isPresent() && byId.get().getStatus() == InstantiationTask.TaskStatus.COMPLETED) {
                String jenaModelName = resolveJenaModelName(byId.get());
                log.info("通过 taskId {} 找到实例化任务 (v{})，使用 TDB2 模型: {}",
                        ontologyId, byId.get().getVersion(), jenaModelName);
                queryResult = reasoningService.executeSparqlQuery(jenaModelName, query);
            }

            // 再尝试作为 ontologyId 查找
            if (!queryResult.isSuccess() && queryResult.getErrorMessage() != null
                    && queryResult.getErrorMessage().contains("本体未加载到 TDB2")) {
                List<InstantiationTask> tasks = instantiationTaskRepository.findByOntologyId(ontologyId);
                Optional<InstantiationTask> completedTask = tasks.stream()
                        .filter(t -> t.getStatus() == InstantiationTask.TaskStatus.COMPLETED)
                        .max(Comparator.comparing(InstantiationTask::getVersion,
                                Comparator.nullsLast(Comparator.reverseOrder())));
                if (completedTask.isPresent()) {
                    String jenaModelName = resolveJenaModelName(completedTask.get());
                    log.info("通过 ontologyId {} 找到实例化任务 {} (v{})，使用 TDB2 模型: {}",
                            ontologyId, completedTask.get().getId(), completedTask.get().getVersion(), jenaModelName);
                    queryResult = reasoningService.executeSparqlQuery(jenaModelName, query);
                } else {
                    log.warn("本体 {} 没有已完成的实例化任务", ontologyId);
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ontologyId", ontologyId);
        result.put("queryType", "sparql");
        result.put("status", queryResult.isSuccess() ? "success" : "error");
        result.put("variables", queryResult.getVariables());
        result.put("bindings", queryResult.getResults());
        result.put("totalCount", queryResult.getResultCount());

        if (!queryResult.isSuccess()) {
            result.put("errorMessage", queryResult.getErrorMessage());
        }

        return Result.success(result);
    }

    /** 获取实例化任务的 Jena 命名图名称 */
    private String resolveJenaModelName(InstantiationTask task) {
        String name = task.getJenaModelName();
        if (name != null && !name.isBlank()) return name;
        // 兼容旧格式
        return "inst_" + task.getId();
    }

    /**
     * 自然语言查询
     */
    @PostMapping("/nl")
    @Operation(summary = "自然语言查询", description = "使用自然语言提问，系统自动转换为 SPARQL 并返回结果")
    public Result<Map<String, Object>> naturalLanguageQuery(@RequestBody Map<String, String> request) {
        String question = request.get("question");
        String ontologyId = request.get("ontologyId");

        log.info("执行自然语言查询, 本体: {}, 问题: {}", ontologyId, question);

        // TODO: 实际调用 LLM 将自然语言转换为 SPARQL，然后执行查询
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ontologyId", ontologyId);
        result.put("queryType", "natural_language");
        result.put("originalQuestion", question);
        result.put("generatedSparql", "SELECT ?s ?p ?o WHERE { ?s ?p ?o } LIMIT 10");
        result.put("status", "success");
        result.put("answer", "根据查询结果，系统中包含以下信息...");
        result.put("bindings", List.of());
        result.put("totalCount", 0);

        return Result.success(result);
    }
}
