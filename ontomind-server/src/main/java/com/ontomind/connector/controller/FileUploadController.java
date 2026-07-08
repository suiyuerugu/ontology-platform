package com.ontomind.connector.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.common.response.Result;
import com.ontomind.connector.model.FileUpload;
import com.ontomind.connector.model.TableSchema;
import com.ontomind.connector.service.FileUploadService;
import com.ontomind.connector.storage.StorageException;
import com.ontomind.connector.storage.StorageStrategy;
import com.ontomind.connector.storage.StorageStrategyFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.annotation.PreDestroy;
import java.io.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;

/**
 * 文件上传控制器
 */
@Slf4j
@Tag(name = "文件上传管理", description = "文件上传、解析和虚拟表生成")
@RestController
@RequestMapping("/api/v1/file-uploads")
@RequiredArgsConstructor
public class FileUploadController {

    private final FileUploadService fileUploadService;
    private final StorageStrategyFactory storageStrategyFactory;
    private final ObjectMapper objectMapper;

    @Value("${agent.base-url:http://localhost:8000}")
    private String agentServiceUrl;

    private static final java.net.http.HttpClient SHARED_HTTP_CLIENT = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(30))
            .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
            .version(java.net.http.HttpClient.Version.HTTP_1_1)  // 使用 HTTP/1.1 避免大请求的兼容性问题
            .build();

    private final ExecutorService sseExecutor = new ThreadPoolExecutor(
            4, 32, 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(256),
            r -> { Thread t = new Thread(r); t.setName("sse-upload-" + Thread.currentThread().getId()); t.setDaemon(true); return t; },
            new ThreadPoolExecutor.CallerRunsPolicy()
    );

    @PreDestroy
    public void destroy() {
        sseExecutor.shutdown();
        try { sseExecutor.awaitTermination(10, TimeUnit.SECONDS); }
        catch (InterruptedException e) { sseExecutor.shutdownNow(); }
    }

    @Operation(summary = "上传文件")
    @PostMapping
    public Result<FileUpload> uploadFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "default") String tenantId,
            @RequestParam(required = false) String configJson) {
        return Result.success(fileUploadService.uploadFile(file, tenantId, configJson));
    }

    @Operation(summary = "获取文件上传记录列表")
    @GetMapping
    public Result<List<FileUpload>> listFileUploads(
            @RequestParam(defaultValue = "default") String tenantId) {
        return Result.success(fileUploadService.listFileUploads(tenantId));
    }

    @Operation(summary = "获取所有已完成的文件（跨文件夹）")
    @GetMapping("/all-completed")
    public Result<List<FileUpload>> listAllCompletedFiles() {
        return Result.success(fileUploadService.listAllCompletedFileUploads());
    }

    // 已知静态端点名称列表（用于排除 /{id} 的误匹配）
    private static final Set<String> KNOWN_ENDPOINTS = Set.of(
            "convert-to-markdown-stream", "all-completed"
    );

    @Operation(summary = "获取文件上传记录详情")
    @GetMapping("/{id}")
    public Result<FileUpload> getFileUpload(@PathVariable String id) {
        // 防止静态端点名被当作 ID 处理（当 GET 请求误到达此端点时）
        if (KNOWN_ENDPOINTS.contains(id)) {
            throw new com.ontomind.common.exception.NotFoundException(
                    "请使用 POST 方法访问此端点: /" + id);
        }
        return Result.success(fileUploadService.getFileUpload(id));
    }

    @Operation(summary = "删除文件上传记录")
    @DeleteMapping("/{id}")
    public Result<Void> deleteFileUpload(@PathVariable String id) {
        fileUploadService.deleteFileUpload(id);
        return Result.success(null);
    }

    @Operation(summary = "解析文件并生成虚拟表定义")
    @PostMapping("/{id}/parse")
    public Result<TableSchema> parseFileAndCreateVirtualTable(@PathVariable String id) {
        return Result.success(fileUploadService.parseFileAndCreateVirtualTable(id));
    }

    @Operation(summary = "测试文件解析")
    @PostMapping("/{id}/test-parse")
    public Result<FileUploadService.FileParseTestResult> testFileParse(@PathVariable String id) {
        return Result.success(fileUploadService.testFileParse(id));
    }

    @Operation(summary = "预览文件内容")
    @GetMapping("/{id}/preview")
    public Result<List<List<String>>> previewFileContent(
            @PathVariable String id,
            @RequestParam(defaultValue = "10") int limit) {
        return Result.success(fileUploadService.previewFileContent(id, limit));
    }

    @Operation(summary = "重新处理文件")
    @PostMapping("/{id}/reprocess")
    public Result<Void> reprocessFile(@PathVariable String id) {
        fileUploadService.processFileAsync(id);
        return Result.success(null);
    }

    @Operation(summary = "获取文件下载URL")
    @GetMapping("/{id}/download-url")
    public Result<String> getFileDownloadUrl(
            @PathVariable String id,
            @RequestParam(defaultValue = "3600") int expiresInSeconds) {
        return Result.success(fileUploadService.getFileDownloadUrl(id, expiresInSeconds));
    }

    @Operation(summary = "获取文件预览URL")
    @GetMapping("/{id}/preview-url")
    public Result<String> getFilePreviewUrl(@PathVariable String id) {
        String previewUrl = fileUploadService.getFilePreviewUrl(id);
        return Result.success(previewUrl);
    }

    @Operation(summary = "下载/预览文件内容（流式响应）")
    @GetMapping("/{id}/download")
    public void downloadFile(@PathVariable String id, HttpServletResponse response) throws IOException {
        FileUpload fileUpload = fileUploadService.getFileUpload(id);

        // 获取存储策略
        StorageStrategy storageStrategy;
        if (fileUpload.getStorageType() != null) {
            storageStrategy = storageStrategyFactory.getStrategy(
                    StorageStrategy.StorageType.valueOf(fileUpload.getStorageType().name()));
        } else {
            storageStrategy = storageStrategyFactory.getDefaultStrategy();
        }

        // 设置响应头
        String contentType = determineContentType(fileUpload.getOriginalFilename());
        response.setContentType(contentType);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "inline; filename*=UTF-8''" + URLEncoder.encode(fileUpload.getOriginalFilename(), StandardCharsets.UTF_8));

        // 流式写入
        try (InputStream inputStream = storageStrategy.getFileInputStream(fileUpload.getStoragePath());
             OutputStream outputStream = response.getOutputStream()) {
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, bytesRead);
            }
            outputStream.flush();
        } catch (Exception e) {
            log.error("文件下载失败: {}", id, e);
            if (!response.isCommitted()) {
                response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "文件下载失败: " + e.getMessage());
            }
        }
    }

    /**
     * 根据文件名推断 Content-Type
     */
    private String determineContentType(String filename) {
        if (filename == null) return MediaType.APPLICATION_OCTET_STREAM_VALUE;
        String lower = filename.toLowerCase();
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return MediaType.IMAGE_JPEG_VALUE;
        if (lower.endsWith(".png")) return MediaType.IMAGE_PNG_VALUE;
        if (lower.endsWith(".gif")) return MediaType.IMAGE_GIF_VALUE;
        if (lower.endsWith(".bmp")) return "image/bmp";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".pdf")) return MediaType.APPLICATION_PDF_VALUE;
        if (lower.endsWith(".csv")) return "text/csv; charset=utf-8";
        if (lower.endsWith(".json")) return "application/json; charset=utf-8";
        if (lower.endsWith(".xml")) return "application/xml; charset=utf-8";
        if (lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".log"))
            return "text/plain; charset=utf-8";
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html; charset=utf-8";
        if (lower.endsWith(".xlsx")) return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        if (lower.endsWith(".xls")) return "application/vnd.ms-excel";
        if (lower.endsWith(".docx")) return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        if (lower.endsWith(".doc")) return "application/msword";
        return MediaType.APPLICATION_OCTET_STREAM_VALUE;
    }

    @PostMapping(value = "/convert-to-markdown-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "流式将文件转换为Markdown", description = "上传文件，通过大模型SSE实时返回Markdown转换结果")
    public SseEmitter convertToMarkdownStream(
            @RequestParam("fileIds") String fileIds, // 支持多个文件ID，逗号分隔
            @RequestParam(value = "providerId", required = false) String providerId,
            @RequestParam(value = "modelId", required = false) String modelId,
            @RequestParam(value = "systemPrompt", required = false) String systemPrompt,
            @RequestParam(value = "refTemplateFileId", required = false) String refTemplateFileId,
            @RequestParam(value = "refExampleFileId", required = false) String refExampleFileId,
            jakarta.servlet.http.HttpServletRequest httpRequest) {
        // 优先从 POST body 的 JSON 中读取 systemPrompt（避免 URL 过长导致 431 错误）
        if ((systemPrompt == null || systemPrompt.isBlank())) {
            try {
                String contentType = httpRequest.getContentType();
                if (contentType != null && contentType.contains("application/json")) {
                    String body = new String(httpRequest.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    if (!body.isBlank()) {
                        com.fasterxml.jackson.databind.JsonNode node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
                        if (node.has("systemPrompt")) {
                            systemPrompt = node.get("systemPrompt").asText();
                        }
                        // 也从 body 中读取参考文件 ID
                        if (refTemplateFileId == null && node.has("refTemplateFileId")) {
                            refTemplateFileId = node.get("refTemplateFileId").asText();
                        }
                        if (refExampleFileId == null && node.has("refExampleFileId")) {
                            refExampleFileId = node.get("refExampleFileId").asText();
                        }
                    }
                }
            } catch (Exception e) {
                // 忽略 JSON 解析错误，使用 null systemPrompt
            }
        }

        // 如果提供了参考文件 ID，在后端读取文件内容并构建完整提示词（替换前端模板中的占位符）
        // 注意：参考模板模式仅支持单个源文件
        String firstFileId = fileIds.split(",")[0].trim();
        if ((refTemplateFileId != null && !refTemplateFileId.isBlank())
                && (refExampleFileId != null && !refExampleFileId.isBlank())) {
            try {
                String sourceContent = readFileContent(firstFileId);
                String templateContent = readFileContent(refTemplateFileId);
                String exampleContent = readFileContent(refExampleFileId);
                String sourceFileName = fileUploadService.getFileUpload(firstFileId).getOriginalFilename();
                String templateFileName = fileUploadService.getFileUpload(refTemplateFileId).getOriginalFilename();
                String exampleFileName = fileUploadService.getFileUpload(refExampleFileId).getOriginalFilename();

                // 先构建文件内容部分
                String fileSection = String.format(
                        "## 输入源文件（文件名：%s）\n%s\n\n### 参考模板（文件名：%s）\n%s\n\n### 参考样例（文件名：%s）\n%s",
                        sourceFileName != null ? sourceFileName : "源文件",
                        sourceContent,
                        templateFileName != null ? templateFileName : "参考模板",
                        templateContent,
                        exampleFileName != null ? exampleFileName : "参考样例",
                        exampleContent
                );

                // 从前端传入的 systemPrompt 中提取用户可能修改过的指令部分（## 指令 之后的内容）
                String userInstruction = "将输入的源markdown文件，严格遵守参考模板markdown文件和参考样例markdown样例，转成新的markdown文件输出，要求把源文件中本体对象、规则等信息全部转换，不能有遗漏，否则影响业务决策，非常关键。";
                if (systemPrompt != null && systemPrompt.contains("## 指令")) {
                    int idx = systemPrompt.indexOf("## 指令");
                    String extracted = systemPrompt.substring(idx + "## 指令".length()).trim();
                    if (!extracted.isBlank()) {
                        userInstruction = extracted;
                    }
                } else if (systemPrompt != null && !systemPrompt.isBlank()) {
                    // 如果用户完全自定义了提示词，直接使用
                    userInstruction = systemPrompt;
                }

                systemPrompt = fileSection + "\n\n## 指令\n" + userInstruction;
            } catch (Exception e) {
                log.warn("读取参考文件失败: template={}, example={}, error={}", refTemplateFileId, refExampleFileId, e.getMessage());
            }
        }
        // 使用 final 变量供 lambda 引用
        final String finalSystemPrompt = systemPrompt;
        SseEmitter emitter = new SseEmitter(900_000L);
        sseExecutor.execute(() -> {
            java.util.concurrent.ScheduledExecutorService heartbeatScheduler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
            java.util.concurrent.ScheduledFuture<?> heartbeatFuture = null;
            try {
                heartbeatFuture = heartbeatScheduler.scheduleAtFixedRate(() -> {
                    try { emitter.send(SseEmitter.event().comment("heartbeat")); } catch (Exception ignored) {}
                }, 15, 15, java.util.concurrent.TimeUnit.SECONDS);

                // 读取多个文件并合并内容
                StringBuilder fileContentBuilder = new StringBuilder();
                StringBuilder fileNamesBuilder = new StringBuilder();
                String[] fileIdArray = fileIds.split(",");

                for (int i = 0; i < fileIdArray.length; i++) {
                    String fid = fileIdArray[i].trim();
                    if (fid.isEmpty()) continue;

                    FileUpload fileUpload = fileUploadService.getFileUpload(fid);
                    StorageStrategy storageStrategy;
                    if (fileUpload.getStorageType() != null) {
                        storageStrategy = storageStrategyFactory.getStrategy(
                                StorageStrategy.StorageType.valueOf(fileUpload.getStorageType().name()));
                    } else {
                        storageStrategy = storageStrategyFactory.getDefaultStrategy();
                    }

                    String filename = fileUpload.getOriginalFilename() != null ? fileUpload.getOriginalFilename() : "";
                    String singleFileContent;
                    try (InputStream is = storageStrategy.getFileInputStream(fileUpload.getStoragePath())) {
                        singleFileContent = extractTextContent(is, filename);
                    }

                    // 添加文件分隔符和内容
                    if (fileIdArray.length > 1) {
                        fileContentBuilder.append("\n\n---\n\n## 文件 ").append(i + 1).append("：").append(filename).append("\n\n");
                    }
                    fileContentBuilder.append(singleFileContent);

                    if (i > 0) fileNamesBuilder.append(", ");
                    fileNamesBuilder.append(filename);
                }

                String fileContent = fileContentBuilder.toString();
                String filenames = fileNamesBuilder.toString();

                log.info("文件转Markdown: fileIds={}, filenames={}, contentLen={}", fileIds, filenames, fileContent.length());

                Map<String, Object> requestBody = new HashMap<>();
                requestBody.put("file_content", fileContent);
                requestBody.put("filename", filenames); // 多个文件名用逗号分隔
                if (providerId != null && !providerId.isBlank()) requestBody.put("provider_id", providerId);
                if (modelId != null && !modelId.isBlank()) requestBody.put("model_id", modelId);
                if (finalSystemPrompt != null && !finalSystemPrompt.isBlank()) requestBody.put("system_prompt", finalSystemPrompt);
                String jsonBody = objectMapper.writeValueAsString(requestBody);

                log.info("文件转Markdown请求: contentLen={}, jsonBodyLen={}, providerId={}, modelId={}, systemPromptLen={}",
                        fileContent.length(), jsonBody.length(), providerId, modelId,
                        finalSystemPrompt != null ? finalSystemPrompt.length() : 0);

                java.net.http.HttpClient client = SHARED_HTTP_CLIENT;
                java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                        .uri(java.net.URI.create(agentServiceUrl + "/agent/file-to-markdown-stream"))
                        .header("Content-Type", "application/json")
                        .POST(java.net.http.HttpRequest.BodyPublishers.ofString(jsonBody))
                        .timeout(java.time.Duration.ofSeconds(900))
                        .build();

                log.info("发送请求到 Agent 服务: {}", agentServiceUrl + "/agent/file-to-markdown-stream");
                java.net.http.HttpResponse<InputStream> response = client.send(request,
                        java.net.http.HttpResponse.BodyHandlers.ofInputStream());

                log.info("Agent 服务响应: statusCode={}", response.statusCode());

                int statusCode = response.statusCode();
                if (statusCode != 200) {
                    String errorBody = new String(response.body().readAllBytes(), StandardCharsets.UTF_8);
                    log.error("Agent服务返回非200状态码: status={}, body={}", statusCode, errorBody);
                    Map<String, Object> errorData = new HashMap<>();
                    errorData.put("error", true);
                    // 解析 FastAPI 错误详情，提供更有用的错误信息
                    String errorMessage = "AI服务异常(HTTP " + statusCode + ")";
                    if (errorBody.contains("detail")) {
                        try {
                            com.fasterxml.jackson.databind.JsonNode errorJson = objectMapper.readTree(errorBody);
                            com.fasterxml.jackson.databind.JsonNode detailNode = errorJson.get("detail");
                            if (detailNode != null) {
                                if (detailNode.isArray() && detailNode.size() > 0) {
                                    StringBuilder details = new StringBuilder();
                                    for (com.fasterxml.jackson.databind.JsonNode d : detailNode) {
                                        String msg = d.has("msg") ? d.get("msg").asText() : "";
                                        if (!msg.isEmpty()) {
                                            if (details.length() > 0) details.append("; ");
                                            details.append(msg);
                                        }
                                    }
                                    if (details.length() > 0) {
                                        errorMessage = "请求参数验证失败: " + details;
                                    }
                                } else if (detailNode.isTextual()) {
                                    String detailText = detailNode.asText();
                                    if (!detailText.isEmpty()) {
                                        errorMessage = detailText;
                                    }
                                }
                            }
                        } catch (Exception parseEx) {
                            log.warn("解析错误详情失败: {}", parseEx.getMessage());
                        }
                    } else if (statusCode == 500 && !errorBody.isEmpty()) {
                        String truncated = errorBody.length() > 300 ? errorBody.substring(0, 300) + "..." : errorBody;
                        errorMessage = "AI服务内部错误: " + truncated;
                    }
                    errorData.put("message", errorMessage);
                    emitter.send(SseEmitter.event().data(errorData, MediaType.APPLICATION_JSON));
                    emitter.completeWithError(new RuntimeException("Agent returned HTTP " + statusCode + ": " + errorBody));
                    return;
                }

                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("data:")) {
                            String data = line.substring(5).trim();
                            if (!data.isEmpty()) {
                                emitter.send(SseEmitter.event().data(data));
                            }
                            if (data.contains("\"done\":true") || data.contains("\"done\": true")) {
                                log.info("文件转Markdown SSE完成");
                                break;
                            }
                        }
                    }
                }
                log.info("文件转Markdown SSE emitter complete");
                emitter.complete();
            } catch (java.io.IOException e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                log.error("文件转Markdown SSE IOException: {}", msg, e);
                try {
                    String errorMsg;
                    if (e instanceof java.net.ConnectException) {
                        errorMsg = "无法连接Agent服务，请确认Agent已启动";
                    } else if ("closed".equalsIgnoreCase(msg) || msg.toLowerCase().contains("connection")) {
                        errorMsg = "AI模型服务连接中断，请检查模型配置（API地址、密钥）或稍后重试";
                    } else {
                        errorMsg = "AI服务通信异常: " + msg;
                    }
                    Map<String, Object> errorData = new HashMap<>();
                    errorData.put("error", true);
                    errorData.put("message", errorMsg);
                    emitter.send(SseEmitter.event().data(errorData, MediaType.APPLICATION_JSON));
                } catch (Exception ignored) {}
                emitter.completeWithError(e);
            } catch (Exception e) {
                log.error("文件转Markdown SSE失败", e);
                try {
                    String errorMsg;
                    if (e instanceof java.net.ConnectException) {
                        errorMsg = "无法连接Agent服务，请确认Agent已启动";
                    } else {
                        errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    }
                    Map<String, Object> errorData = new HashMap<>();
                    errorData.put("error", true);
                    errorData.put("message", errorMsg);
                    emitter.send(SseEmitter.event().data(errorData, MediaType.APPLICATION_JSON));
                } catch (Exception ignored) {}
                emitter.completeWithError(e);
            } finally {
                if (heartbeatFuture != null) heartbeatFuture.cancel(false);
                heartbeatScheduler.shutdown();
            }
        });
        return emitter;
    }

    // ==================== 文件文本提取工具方法 ====================

    /** 纯文本文件扩展名集合 */
    private static final Set<String> TEXT_EXTENSIONS = Set.of(
            "txt", "md", "csv", "json", "xml", "yaml", "yml", "log", "html", "htm",
            "ini", "cfg", "conf", "properties", "sql", "py", "java", "js", "ts", "tsx",
            "jsx", "css", "scss", "less", "sh", "bat", "rtf");

    /**
     * 读取文件原始文本内容（用于参考模板/样例等 Markdown 文件）
     */
    private String readFileContent(String fileId) throws IOException, StorageException {
        FileUpload fileUpload = fileUploadService.getFileUpload(fileId);
        StorageStrategy storageStrategy;
        if (fileUpload.getStorageType() != null) {
            storageStrategy = storageStrategyFactory.getStrategy(
                    StorageStrategy.StorageType.valueOf(fileUpload.getStorageType().name()));
        } else {
            storageStrategy = storageStrategyFactory.getDefaultStrategy();
        }
        try (InputStream is = storageStrategy.getFileInputStream(fileUpload.getStoragePath())) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * 根据文件类型提取纯文本内容。
     * 对二进制文件（xlsx/docx/pdf/doc等）使用 POI/PDFBox 提取文本，
     * 对纯文本文件直接读取为字符串。
     */
    private String extractTextContent(InputStream inputStream, String filename) throws IOException {
        String extension = getFileExtension(filename);
        if (extension == null) {
            // 无扩展名，检测是否为二进制
            byte[] bytes = inputStream.readAllBytes();
            if (isLikelyBinary(bytes)) {
                return "[无法识别的文件格式（无扩展名），请确保文件为文本格式或具有正确的扩展名（如 .xlsx、.docx、.pdf 等）]";
            }
            return new String(bytes, StandardCharsets.UTF_8);
        }

        switch (extension.toLowerCase()) {
            case "xlsx":
            case "xls":
                return extractExcelText(inputStream);
            case "docx":
                return extractDocxText(inputStream);
            case "doc":
                return extractDocText(inputStream);
            case "pdf":
                return extractPdfText(inputStream);
            case "pptx":
                return "[PowerPoint 文件暂不支持文本提取，请先将 PPT 导出为 PDF 或 Word 后再转换]";
            default:
                if (TEXT_EXTENSIONS.contains(extension.toLowerCase())) {
                    return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
                }
                // 未知格式，检测是否为二进制后再决定
                byte[] bytes = inputStream.readAllBytes();
                if (isLikelyBinary(bytes)) {
                    return "[不支持的文件格式 (." + extension + ")，该文件为二进制格式无法提取文本。支持的格式：xlsx、xls、docx、doc、pdf 及常见文本格式]";
                }
                return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    /** 检测字节数组是否可能是二进制文件（而非纯文本） */
    private boolean isLikelyBinary(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return false;
        int checkLen = Math.min(bytes.length, 8192);
        int nullCount = 0;
        int nonPrintableCount = 0;
        for (int i = 0; i < checkLen; i++) {
            int b = bytes[i] & 0xFF;
            if (b == 0) nullCount++;
            else if (b < 0x09 || (b > 0x0D && b < 0x20) || b > 0x7E) {
                // 允许常见的控制字符（\t=0x09, \n=0x0A, \r=0x0D）
                // 允许 UTF-8 多字节字符（高字节 >= 0x80）
                if (b > 0x7E && b < 0xC0) nonPrintableCount++; // 不合法的 UTF-8 单独字节
            }
        }
        // 如果包含 null 字节或大量非打印字符，认为是二进制
        if (nullCount > 0) return true;
        return (double) nonPrintableCount / checkLen > 0.05;
    }

    private String extractExcelText(InputStream inputStream) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (Workbook workbook = WorkbookFactory.create(inputStream)) {
            for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
                Sheet sheet = workbook.getSheetAt(i);
                String sheetName = workbook.getSheetName(i);
                sb.append("## 工作表: ").append(sheetName).append("\n\n");
                for (Row row : sheet) {
                    List<String> cells = new ArrayList<>();
                    for (Cell cell : row) {
                        cells.add(getExcelCellValueAsString(cell));
                    }
                    sb.append(String.join(" | ", cells)).append("\n");
                }
                if (i < workbook.getNumberOfSheets() - 1) {
                    sb.append("\n---\n\n");
                }
            }
        }
        return sb.toString();
    }

    private String getExcelCellValueAsString(Cell cell) {
        if (cell == null) return "";
        switch (cell.getCellType()) {
            case STRING:  return cell.getStringCellValue();
            case NUMERIC:
                if (DateUtil.isCellDateFormatted(cell)) {
                    return cell.getDateCellValue().toString();
                }
                double numVal = cell.getNumericCellValue();
                return numVal == Math.floor(numVal) ? String.valueOf((long) numVal) : String.valueOf(numVal);
            case BOOLEAN: return String.valueOf(cell.getBooleanCellValue());
            case FORMULA:
                try {
                    CellType cachedType = cell.getCachedFormulaResultType();
                    if (cachedType == CellType.NUMERIC) {
                        double formulaVal = cell.getNumericCellValue();
                        return formulaVal == Math.floor(formulaVal) ? String.valueOf((long) formulaVal) : String.valueOf(formulaVal);
                    }
                    if (cachedType == CellType.STRING) return cell.getStringCellValue();
                    if (cachedType == CellType.BOOLEAN) return String.valueOf(cell.getBooleanCellValue());
                    return cell.getCellFormula();
                } catch (Exception e) {
                    return cell.getCellFormula();
                }
            case BLANK:   return "";
            default:      return "";
        }
    }

    private String extractDocxText(InputStream inputStream) throws IOException {
        try (XWPFDocument document = new XWPFDocument(inputStream);
             XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
            String text = extractor.getText();
            // 提取表格内容附加到文本后面
            StringBuilder tableSb = new StringBuilder();
            for (int t = 0; t < document.getTables().size(); t++) {
                tableSb.append("\n\n### 表格 ").append(t + 1).append("\n\n");
                for (org.apache.poi.xwpf.usermodel.XWPFTableRow row : document.getTables().get(t).getRows()) {
                    List<String> cells = new ArrayList<>();
                    for (org.apache.poi.xwpf.usermodel.XWPFTableCell cell : row.getTableCells()) {
                        cells.add(cell.getText().trim());
                    }
                    tableSb.append(String.join(" | ", cells)).append("\n");
                }
            }
            return text + tableSb;
        }
    }

    private String extractDocText(InputStream inputStream) throws IOException {
        try (HWPFDocument document = new HWPFDocument(inputStream);
             WordExtractor extractor = new WordExtractor(document)) {
            return extractor.getText();
        }
    }

    private String extractPdfText(InputStream inputStream) throws IOException {
        try (PDDocument document = PDDocument.load(inputStream)) {
            PDFTextStripper stripper = new PDFTextStripper();
            return stripper.getText(document);
        }
    }

    private String getFileExtension(String filename) {
        if (filename == null || !filename.contains(".")) return null;
        int dotIndex = filename.lastIndexOf('.');
        return dotIndex < filename.length() - 1 ? filename.substring(dotIndex + 1) : null;
    }
}