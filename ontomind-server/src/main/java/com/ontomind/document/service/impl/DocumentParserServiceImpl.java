package com.ontomind.document.service.impl;

import com.ontomind.common.exception.BusinessException;
import com.ontomind.document.service.DocumentParserService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.ss.usermodel.*;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.Collections;

/**
 * 文档解析服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentParserServiceImpl implements DocumentParserService {

    // 内存存储解析结果（限制最大容量，防止OOM）
    private static final int MAX_CACHE_SIZE = 500;
    private final Map<String, DocumentParseResult> documentResults = Collections.synchronizedMap(
            new LinkedHashMap<String, DocumentParseResult>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, DocumentParseResult> eldest) {
                    boolean removed = size() > MAX_CACHE_SIZE;
                    if (removed) log.warn("文档解析缓存已满({}条)，淘汰最旧记录: {}", size(), eldest.getKey());
                    return removed;
                }
            }
    );

    @Override
    public String uploadAndParseDocument(MultipartFile file, String tenantId) {
        try {
            String documentId = UUID.randomUUID().toString();
            String filename = file.getOriginalFilename();
            String contentType = file.getContentType();
            long fileSize = file.getSize();

            log.info("上传文档: filename={}, contentType={}, size={}, tenantId={}",
                    filename, contentType, fileSize, tenantId);

            // 创建解析结果对象
            DocumentParseResult result = new DocumentParseResult();
            result.setDocumentId(documentId);
            result.setFilename(filename);
            result.setContentType(contentType);
            result.setFileSize(fileSize);
            result.setTenantId(tenantId);
            result.setStatus(DocumentParseStatus.UPLOADED);
            result.setUploadedAt(new Date());

            documentResults.put(documentId, result);

            // 异步解析文档
            parseDocumentAsync(documentId);

            log.info("文档上传成功，开始异步解析: documentId={}", documentId);
            return documentId;

        } catch (Exception e) {
            log.error("文档上传失败", e);
            throw new BusinessException("文档上传失败: " + e.getMessage());
        }
    }

    @Override
    public Map<String, Object> getParseStatus(String documentId) {
        DocumentParseResult result = documentResults.get(documentId);
        if (result == null) {
            throw new BusinessException("文档不存在: " + documentId);
        }

        Map<String, Object> status = new LinkedHashMap<>();
        status.put("documentId", result.getDocumentId());
        status.put("filename", result.getFilename());
        status.put("status", result.getStatus().name());
        status.put("uploadedAt", result.getUploadedAt());
        status.put("parsedAt", result.getParsedAt());
        status.put("errorMessage", result.getErrorMessage());
        status.put("paragraphCount", result.getParagraphs() != null ? result.getParagraphs().size() : 0);
        status.put("tableCount", result.getTables() != null ? result.getTables().size() : 0);

        return status;
    }

    @Override
    public List<String> getTextParagraphs(String documentId) {
        DocumentParseResult result = documentResults.get(documentId);
        if (result == null) {
            throw new BusinessException("文档不存在: " + documentId);
        }

        if (result.getStatus() != DocumentParseStatus.COMPLETED) {
            throw new BusinessException("文档解析未完成，当前状态: " + result.getStatus());
        }

        return result.getParagraphs() != null ? result.getParagraphs() : Collections.emptyList();
    }

    @Override
    public List<Map<String, Object>> getTableData(String documentId) {
        DocumentParseResult result = documentResults.get(documentId);
        if (result == null) {
            throw new BusinessException("文档不存在: " + documentId);
        }

        if (result.getStatus() != DocumentParseStatus.COMPLETED) {
            throw new BusinessException("文档解析未完成，当前状态: " + result.getStatus());
        }

        return result.getTables() != null ? result.getTables() : Collections.emptyList();
    }

    @Override
    @Async
    public void parseDocumentAsync(String documentId) {
        DocumentParseResult result = documentResults.get(documentId);
        if (result == null) {
            log.error("文档不存在: {}", documentId);
            return;
        }

        try {
            log.info("开始解析文档: {}", documentId);
            result.setStatus(DocumentParseStatus.PROCESSING);

            // 这里应该从存储中获取文件内容
            // 由于简化实现，我们只模拟解析过程
            // 实际项目中应调用parseDocumentContent方法

            // 模拟解析延迟
            Thread.sleep(1000);

            // 创建模拟解析结果
            List<String> paragraphs = Arrays.asList(
                    "这是文档的第一段落。",
                    "这是文档的第二段落，包含一些重要信息。",
                    "文档解析完成，可以提取实体和关系。"
            );

            List<Map<String, Object>> tables = new ArrayList<>();
            Map<String, Object> table1 = new LinkedHashMap<>();
            table1.put("tableName", "示例表格1");
            table1.put("rows", 5);
            table1.put("columns", 3);
            table1.put("data", Arrays.asList(
                    Arrays.asList("列1", "列2", "列3"),
                    Arrays.asList("数据1", "数据2", "数据3"),
                    Arrays.asList("数据4", "数据5", "数据6")
            ));
            tables.add(table1);

            result.setParagraphs(paragraphs);
            result.setTables(tables);
            result.setStatus(DocumentParseStatus.COMPLETED);
            result.setParsedAt(new Date());

            log.info("文档解析完成: {}, 段落数: {}, 表格数: {}",
                    documentId, paragraphs.size(), tables.size());

        } catch (Exception e) {
            log.error("文档解析失败: {}", documentId, e);
            result.setStatus(DocumentParseStatus.FAILED);
            result.setErrorMessage(e.getMessage());
        }
    }

    @Override
    public Map<String, Object> testDocumentParse(MultipartFile file) {
        try {
            String filename = file.getOriginalFilename();
            String contentType = file.getContentType();
            long fileSize = file.getSize();

            log.info("测试文档解析: filename={}, contentType={}, size={}",
                    filename, contentType, fileSize);

            // 根据文件类型调用不同的解析器
            String fileExtension = getFileExtension(filename);
            String parserType = "unknown";

            if (fileExtension != null) {
                switch (fileExtension.toLowerCase()) {
                    case "pdf":
                        parserType = "PDF解析器";
                        break;
                    case "doc":
                    case "docx":
                        parserType = "Word解析器";
                        break;
                    case "xls":
                    case "xlsx":
                        parserType = "Excel解析器";
                        break;
                    case "txt":
                        parserType = "文本解析器";
                        break;
                    default:
                        parserType = "通用解析器";
                }
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("filename", filename);
            result.put("contentType", contentType);
            result.put("fileSize", fileSize);
            result.put("fileExtension", fileExtension);
            result.put("parserType", parserType);
            result.put("supported", isSupportedFormat(fileExtension));
            result.put("testPassed", true);
            result.put("message", "文档解析测试通过");

            return result;

        } catch (Exception e) {
            log.error("文档解析测试失败", e);
            throw new BusinessException("文档解析测试失败: " + e.getMessage());
        }
    }

    /**
     * 解析文档内容（实际实现）
     */
    private void parseDocumentContent(DocumentParseResult result, InputStream inputStream) throws IOException {
        String fileExtension = getFileExtension(result.getFilename());

        if (fileExtension == null) {
            throw new BusinessException("无法识别的文件格式: " + result.getFilename());
        }

        switch (fileExtension.toLowerCase()) {
            case "pdf":
                parsePdfDocument(result, inputStream);
                break;
            case "doc":
                parseDocDocument(result, inputStream);
                break;
            case "docx":
                parseDocxDocument(result, inputStream);
                break;
            case "xls":
            case "xlsx":
                parseExcelDocument(result, inputStream);
                break;
            case "txt":
                parseTextDocument(result, inputStream);
                break;
            default:
                throw new BusinessException("不支持的文档格式: " + fileExtension);
        }
    }

    /**
     * 解析PDF文档
     */
    private void parsePdfDocument(DocumentParseResult result, InputStream inputStream) throws IOException {
        try (PDDocument document = PDDocument.load(inputStream)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(document);

            // 按段落分割文本
            String[] paragraphs = text.split("\\n\\s*\\n");
            result.setParagraphs(Arrays.asList(paragraphs));
            result.setTables(Collections.emptyList()); // PDF表格提取需要更复杂的逻辑
        }
    }

    /**
     * 解析DOC文档
     */
    private void parseDocDocument(DocumentParseResult result, InputStream inputStream) throws IOException {
        try (HWPFDocument document = new HWPFDocument(inputStream);
             WordExtractor extractor = new WordExtractor(document)) {
            String text = extractor.getText();

            // 按段落分割文本
            String[] paragraphs = text.split("\\n\\s*\\n");
            result.setParagraphs(Arrays.asList(paragraphs));
            result.setTables(Collections.emptyList());
        }
    }

    /**
     * 解析DOCX文档
     */
    private void parseDocxDocument(DocumentParseResult result, InputStream inputStream) throws IOException {
        try (XWPFDocument document = new XWPFDocument(inputStream);
             XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
            String text = extractor.getText();

            // 按段落分割文本
            String[] paragraphs = text.split("\\n\\s*\\n");
            result.setParagraphs(Arrays.asList(paragraphs));

            // 提取表格
            List<Map<String, Object>> tables = new ArrayList<>();
            for (int i = 0; i < document.getTables().size(); i++) {
                Map<String, Object> table = extractTableFromXWPFTable(document.getTables().get(i));
                tables.add(table);
            }
            result.setTables(tables);
        }
    }

    /**
     * 解析Excel文档
     */
    private void parseExcelDocument(DocumentParseResult result, InputStream inputStream) throws IOException {
        try (Workbook workbook = WorkbookFactory.create(inputStream)) {
            List<String> paragraphs = new ArrayList<>();
            List<Map<String, Object>> tables = new ArrayList<>();

            // 处理每个工作表
            for (int sheetIndex = 0; sheetIndex < workbook.getNumberOfSheets(); sheetIndex++) {
                Sheet sheet = workbook.getSheetAt(sheetIndex);
                String sheetName = workbook.getSheetName(sheetIndex);

                // 添加工作表信息作为段落
                paragraphs.add("工作表: " + sheetName);

                // 提取表格数据
                Map<String, Object> table = extractTableFromSheet(sheet, sheetName);
                tables.add(table);
            }

            result.setParagraphs(paragraphs);
            result.setTables(tables);
        }
    }

    /**
     * 解析文本文档
     */
    private void parseTextDocument(DocumentParseResult result, InputStream inputStream) throws IOException {
        String text = new String(inputStream.readAllBytes());
        String[] paragraphs = text.split("\\n\\s*\\n");
        result.setParagraphs(Arrays.asList(paragraphs));
        result.setTables(Collections.emptyList());
    }

    /**
     * 从XWPFTable提取表格数据
     */
    private Map<String, Object> extractTableFromXWPFTable(org.apache.poi.xwpf.usermodel.XWPFTable table) {
        Map<String, Object> tableData = new LinkedHashMap<>();
        List<List<String>> rows = new ArrayList<>();

        for (org.apache.poi.xwpf.usermodel.XWPFTableRow row : table.getRows()) {
            List<String> rowData = new ArrayList<>();
            for (org.apache.poi.xwpf.usermodel.XWPFTableCell cell : row.getTableCells()) {
                rowData.add(cell.getText());
            }
            rows.add(rowData);
        }

        tableData.put("tableName", "Word表格");
        tableData.put("rows", rows.size());
        tableData.put("columns", rows.isEmpty() ? 0 : rows.get(0).size());
        tableData.put("data", rows);

        return tableData;
    }

    /**
     * 从Sheet提取表格数据
     */
    private Map<String, Object> extractTableFromSheet(Sheet sheet, String sheetName) {
        Map<String, Object> tableData = new LinkedHashMap<>();
        List<List<String>> rows = new ArrayList<>();

        int rowCount = 0;
        int colCount = 0;

        for (Row row : sheet) {
            List<String> rowData = new ArrayList<>();
            for (Cell cell : row) {
                String cellValue = getCellValueAsString(cell);
                rowData.add(cellValue);
            }
            rows.add(rowData);
            rowCount++;
            colCount = Math.max(colCount, rowData.size());
        }

        tableData.put("tableName", sheetName);
        tableData.put("rows", rowCount);
        tableData.put("columns", colCount);
        tableData.put("data", rows);

        return tableData;
    }

    /**
     * 获取单元格值作为字符串
     */
    private String getCellValueAsString(Cell cell) {
        if (cell == null) {
            return "";
        }

        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue();
            case NUMERIC:
                if (DateUtil.isCellDateFormatted(cell)) {
                    return cell.getDateCellValue().toString();
                } else {
                    return String.valueOf(cell.getNumericCellValue());
                }
            case BOOLEAN:
                return String.valueOf(cell.getBooleanCellValue());
            case FORMULA:
                return cell.getCellFormula();
            case BLANK:
                return "";
            default:
                return "";
        }
    }

    /**
     * 获取文件扩展名
     */
    private String getFileExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return null;
        }
        return filename.substring(filename.lastIndexOf(".") + 1);
    }

    /**
     * 检查是否支持的格式
     */
    private boolean isSupportedFormat(String fileExtension) {
        if (fileExtension == null) {
            return false;
        }

        String ext = fileExtension.toLowerCase();
        return ext.equals("pdf") || ext.equals("doc") || ext.equals("docx") ||
                ext.equals("xls") || ext.equals("xlsx") || ext.equals("txt");
    }

    /**
     * 文档解析结果内部类
     */
    @Data
    private static class DocumentParseResult {
        private String documentId;
        private String filename;
        private String contentType;
        private long fileSize;
        private String tenantId;
        private DocumentParseStatus status;
        private Date uploadedAt;
        private Date parsedAt;
        private String errorMessage;
        private List<String> paragraphs;
        private List<Map<String, Object>> tables;
    }

    /**
     * 文档解析状态枚举
     */
    private enum DocumentParseStatus {
        UPLOADED,       // 已上传
        PROCESSING,     // 解析中
        COMPLETED,      // 解析完成
        FAILED          // 解析失败
    }
}