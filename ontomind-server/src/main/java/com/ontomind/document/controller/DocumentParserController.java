package com.ontomind.document.controller;

import com.ontomind.common.response.Result;
import com.ontomind.document.service.DocumentParserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * 文档解析控制器
 */
@Tag(name = "文档解析管理", description = "文档上传、解析和内容提取")
@RestController
@RequestMapping("/api/v1/documents")
@RequiredArgsConstructor
public class DocumentParserController {

    private final DocumentParserService documentParserService;

    @Operation(summary = "上传并解析文档")
    @PostMapping("/upload")
    public Result<String> uploadAndParseDocument(
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "default") String tenantId) {
        String documentId = documentParserService.uploadAndParseDocument(file, tenantId);
        return Result.success(documentId);
    }

    @Operation(summary = "获取文档解析状态")
    @GetMapping("/{documentId}/status")
    public Result<Map<String, Object>> getParseStatus(@PathVariable String documentId) {
        Map<String, Object> status = documentParserService.getParseStatus(documentId);
        return Result.success(status);
    }

    @Operation(summary = "获取文档文本段落")
    @GetMapping("/{documentId}/paragraphs")
    public Result<List<String>> getTextParagraphs(@PathVariable String documentId) {
        List<String> paragraphs = documentParserService.getTextParagraphs(documentId);
        return Result.success(paragraphs);
    }

    @Operation(summary = "获取文档表格数据")
    @GetMapping("/{documentId}/tables")
    public Result<List<Map<String, Object>>> getTableData(@PathVariable String documentId) {
        List<Map<String, Object>> tables = documentParserService.getTableData(documentId);
        return Result.success(tables);
    }

    @Operation(summary = "测试文档解析")
    @PostMapping("/test-parse")
    public Result<Map<String, Object>> testDocumentParse(@RequestParam("file") MultipartFile file) {
        Map<String, Object> testResult = documentParserService.testDocumentParse(file);
        return Result.success(testResult);
    }

    @Operation(summary = "触发文档异步解析")
    @PostMapping("/{documentId}/parse")
    public Result<Void> triggerDocumentParse(@PathVariable String documentId) {
        documentParserService.parseDocumentAsync(documentId);
        return Result.success(null);
    }
}