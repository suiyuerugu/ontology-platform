package com.ontomind.document.service;

import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * 文档解析服务接口
 * 支持PDF、Word、Excel等文档格式的解析
 */
public interface DocumentParserService {

    /**
     * 上传并解析文档
     *
     * @param file 文档文件
     * @param tenantId 租户ID
     * @return 解析结果ID
     */
    String uploadAndParseDocument(MultipartFile file, String tenantId);

    /**
     * 获取解析状态
     *
     * @param documentId 文档ID
     * @return 解析状态信息
     */
    Map<String, Object> getParseStatus(String documentId);

    /**
     * 获取解析结果 - 纯文本段落
     *
     * @param documentId 文档ID
     * @return 文本段落列表
     */
    List<String> getTextParagraphs(String documentId);

    /**
     * 获取解析结果 - 表格数据
     *
     * @param documentId 文档ID
     * @return 表格数据列表（每个表格为JSON格式）
     */
    List<Map<String, Object>> getTableData(String documentId);

    /**
     * 异步解析文档
     *
     * @param documentId 文档ID
     */
    void parseDocumentAsync(String documentId);

    /**
     * 测试文档解析
     *
     * @param file 文档文件
     * @return 测试结果
     */
    Map<String, Object> testDocumentParse(MultipartFile file);
}