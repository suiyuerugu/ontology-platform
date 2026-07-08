package com.ontomind.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.client.RestTemplate;

import java.util.Arrays;
import java.util.List;

/**
 * CORS 跨域配置
 */
@Configuration
public class CorsConfig {

    @Value("${cors.allowed-origins:}")
    private String allowedOrigins;

    @Value("${cors.allowed-methods:GET,POST,PUT,DELETE,OPTIONS}")
    private String allowedMethods;

    @Value("${cors.allowed-headers:*}")
    private String allowedHeaders;

    private final Environment env;

    public CorsConfig(Environment env) {
        this.env = env;
    }

    @Bean
    public CorsFilter corsFilter() {
        CorsConfiguration config = new CorsConfiguration();

        // 设置允许的来源
        if (allowedOrigins != null && !allowedOrigins.trim().isEmpty()) {
            List<String> origins = Arrays.asList(allowedOrigins.split(","));
            config.setAllowedOrigins(origins);
        } else {
            // 开发环境允许所有来源，生产环境应该配置具体域名
            String[] activeProfiles = env.getActiveProfiles();
            boolean isProduction = Arrays.stream(activeProfiles).anyMatch(profile ->
                profile.equalsIgnoreCase("prod") || profile.equalsIgnoreCase("production"));

            if (isProduction) {
                throw new IllegalStateException("生产环境必须配置 cors.allowed-origins 属性");
            } else {
                config.addAllowedOriginPattern("*");
            }
        }

        // 设置允许的方法
        if (allowedMethods != null && !allowedMethods.trim().isEmpty()) {
            List<String> methods = Arrays.asList(allowedMethods.split(","));
            config.setAllowedMethods(methods);
        }

        // 设置允许的请求头
        if (allowedHeaders != null && !allowedHeaders.trim().isEmpty()) {
            List<String> headers = Arrays.asList(allowedHeaders.split(","));
            config.setAllowedHeaders(headers);
        }

        // 允许携带凭证
        config.setAllowCredentials(true);

        // 暴露响应头
        config.addExposedHeader("Authorization");
        config.addExposedHeader("Content-Disposition");

        // 预检缓存时间（秒）
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return new CorsFilter(source);
    }

    @Bean
    public RestTemplate restTemplate() {
        return new RestTemplate();
    }
}
