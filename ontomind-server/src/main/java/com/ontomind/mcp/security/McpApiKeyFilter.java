package com.ontomind.mcp.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * MCP API Key 认证过滤器
 * 为 MCP 端点提供可选的 API Key 认证
 */
@Slf4j
@Component
public class McpApiKeyFilter extends OncePerRequestFilter {

    @Value("${mcp.security.enabled:false}")
    private boolean securityEnabled;

    @Value("${mcp.security.api-key:}")
    private String expectedApiKey;

    @Value("${mcp.security.header-name:X-API-Key}")
    private String headerName;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        // 如果安全功能未启用，直接放行
        if (!securityEnabled) {
            filterChain.doFilter(request, response);
            return;
        }

        // 如果未配置 API Key，直接放行
        if (expectedApiKey == null || expectedApiKey.isBlank()) {
            log.warn("MCP 安全已启用但未配置 API Key，请设置 mcp.security.api-key");
            filterChain.doFilter(request, response);
            return;
        }

        // 获取请求中的 API Key
        String providedKey = request.getHeader(headerName);

        // 也支持查询参数方式传递
        if (providedKey == null) {
            providedKey = request.getParameter("api_key");
        }

        // 验证 API Key
        if (providedKey == null || !providedKey.equals(expectedApiKey)) {
            log.warn("MCP API Key 验证失败: remoteAddr={}", request.getRemoteAddr());
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"Unauthorized\",\"message\":\"Invalid or missing API Key\"}");
            return;
        }

        // 验证通过，继续处理请求
        log.debug("MCP API Key 验证成功");
        filterChain.doFilter(request, response);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // 只对 /mcp/** 路径进行过滤
        String path = request.getRequestURI();
        return !path.startsWith("/mcp/");
    }
}
