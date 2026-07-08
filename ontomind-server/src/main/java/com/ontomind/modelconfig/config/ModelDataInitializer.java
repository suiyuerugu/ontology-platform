package com.ontomind.modelconfig.config;

import com.ontomind.modelconfig.model.ModelConfig;
import com.ontomind.modelconfig.model.ModelProvider;
import com.ontomind.modelconfig.repository.ModelConfigRepository;
import com.ontomind.modelconfig.repository.ModelProviderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.UUID;

/**
 * 自动初始化模型配置数据
 * 从环境变量读取 LLM 配置，在启动时自动创建默认供应商和模型
 *
 * 环境变量配置：
 * - DEFAULT_LLM_PROVIDER_TYPE: 供应商类型 (DEEPSEEK, QWEN, OPENAI, ZHIPU, CUSTOM)
 * - DEFAULT_LLM_PROVIDER_NAME: 供应商名称
 * - DEFAULT_LLM_API_URL: API 地址
 * - DEFAULT_LLM_API_KEY: API Key
 * - DEFAULT_LLM_MODEL_ID: 模型 ID
 * - DEFAULT_LLM_MODEL_NAME: 模型显示名称
 * - DEFAULT_LLM_MAX_TOKENS: 最大 token 数
 * - DEFAULT_LLM_TEMPERATURE: 温度参数
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "default.llm.api-key")
public class ModelDataInitializer {

    private final ModelProviderRepository providerRepository;
    private final ModelConfigRepository modelConfigRepository;
    private final Environment env;

    @PostConstruct
    public void init() {
        String apiKey = env.getProperty("default.llm.api-key");
        if (apiKey == null || apiKey.isBlank() || apiKey.equals("sk-xxx")) {
            log.info("未配置有效的 DEFAULT_LLM_API_KEY，跳过模型自动初始化");
            return;
        }

        String providerType = env.getProperty("default.llm.provider-type", "DEEPSEEK");
        String providerName = env.getProperty("default.llm.provider-name", "DeepSeek");
        String apiUrl = env.getProperty("default.llm.api-url", "https://api.deepseek.com");
        String modelId = env.getProperty("default.llm.model-id", "deepseek-chat");
        String modelName = env.getProperty("default.llm.model-name", "DeepSeek Chat");
        Integer maxTokens = env.getProperty("default.llm.max-tokens", Integer.class, 16384);
        Double temperature = env.getProperty("default.llm.temperature", Double.class, 0.7);

        initDefaultProvider(providerType, providerName, apiUrl, apiKey, modelId, modelName, maxTokens, temperature);
    }

    private void initDefaultProvider(String providerType, String providerName, String apiUrl,
                                      String apiKey, String modelId, String modelName,
                                      Integer maxTokens, Double temperature) {
        // 检查是否已存在供应商
        List<ModelProvider> existingProviders = providerRepository.findAllByOrderByCreatedAtDesc();
        if (!existingProviders.isEmpty()) {
            log.info("已存在 {} 个模型供应商，跳过自动初始化", existingProviders.size());
            return;
        }

        try {
            ModelProvider.ProviderType type = ModelProvider.ProviderType.fromValue(providerType);

            ModelProvider provider = ModelProvider.builder()
                    .id(UUID.randomUUID().toString())
                    .name(providerName)
                    .type(type)
                    .apiUrl(apiUrl)
                    .apiKey(apiKey)
                    .status(ModelProvider.ProviderStatus.ACTIVE)
                    .build();

            provider = providerRepository.save(provider);
            log.info("自动创建默认模型供应商: {} (type={}, url={})", providerName, type, apiUrl);

            ModelConfig config = ModelConfig.builder()
                    .id(UUID.randomUUID().toString())
                    .providerId(provider.getId())
                    .modelId(modelId)
                    .name(modelName)
                    .maxTokens(maxTokens)
                    .temperature(temperature)
                    .capabilities("[\"chat\",\"reasoning\"]")
                    .build();

            modelConfigRepository.save(config);
            log.info("自动创建默认模型配置: {} (modelId={}, maxTokens={})", modelName, modelId, maxTokens);

        } catch (Exception e) {
            log.warn("自动初始化模型配置失败: {}", e.getMessage());
        }
    }
}