package com.ontomind.modelconfig.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.modelconfig.model.ModelConfig;
import com.ontomind.modelconfig.model.ModelProvider;
import com.ontomind.modelconfig.repository.ModelConfigRepository;
import com.ontomind.modelconfig.repository.ModelProviderRepository;
import com.ontomind.modelconfig.service.ModelConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ModelConfigServiceImpl implements ModelConfigService {

    private final ModelProviderRepository providerRepository;
    private final ModelConfigRepository modelConfigRepository;
    private final ObjectMapper objectMapper;

    private static final HttpClient SHARED_HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .version(HttpClient.Version.HTTP_1_1)  // 使用 HTTP/1.1 确保兼容性
            .build();

    @Override
    public List<ModelProvider> findAllProviders() {
        return providerRepository.findAllByOrderByCreatedAtDesc().stream()
                .peek(p -> p.setModels(modelConfigRepository.findByProviderIdOrderByCreatedAt(p.getId())))
                .collect(Collectors.toList());
    }

    @Override
    public List<ModelProvider> findActiveProviders() {
        return providerRepository.findByStatusOrderByCreatedAtDesc(ModelProvider.ProviderStatus.ACTIVE).stream()
                .peek(p -> p.setModels(modelConfigRepository.findByProviderIdOrderByCreatedAt(p.getId())))
                .collect(Collectors.toList());
    }

    @Override
    public Optional<ModelProvider> findFirstActiveProvider() {
        return providerRepository.findFirstByStatusOrderByCreatedAtDesc(ModelProvider.ProviderStatus.ACTIVE)
                .map(p -> { p.setModels(modelConfigRepository.findByProviderIdOrderByCreatedAt(p.getId())); return p; });
    }

    @Override
    public ModelProvider findProviderById(String id) {
        ModelProvider provider = providerRepository.findById(id)
                .orElseThrow(() -> new com.ontomind.common.exception.NotFoundException("供应商不存在: " + id));
        provider.setModels(modelConfigRepository.findByProviderIdOrderByCreatedAt(provider.getId()));
        return provider;
    }

    @Override
    @Transactional
    public ModelProvider createProvider(ModelProvider provider) {
        return providerRepository.save(provider);
    }

    @Override
    @Transactional
    public ModelProvider updateProvider(String id, ModelProvider provider) {
        ModelProvider existing = providerRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("供应商不存在: " + id));
        if (provider.getName() != null) existing.setName(provider.getName());
        if (provider.getType() != null) existing.setType(provider.getType());
        if (provider.getApiUrl() != null) existing.setApiUrl(provider.getApiUrl());
        if (provider.getApiKey() != null) existing.setApiKey(provider.getApiKey());
        if (provider.getStatus() != null) existing.setStatus(provider.getStatus());
        return providerRepository.save(existing);
    }

    @Override
    @Transactional
    public void deleteProvider(String id) {
        modelConfigRepository.findByProviderIdOrderByCreatedAt(id).forEach(m -> modelConfigRepository.delete(m));
        providerRepository.deleteById(id);
    }

    @Override
    public boolean testConnection(String id) {
        ModelProvider provider = providerRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("供应商不存在: " + id));
        try {
            String url = provider.getApiUrl().replaceAll("/$", "") + "/models";
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Authorization", "Bearer " + provider.getApiKey())
                    .GET()
                    .timeout(Duration.ofSeconds(15))
                    .build();
            HttpResponse<String> response = SHARED_HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200;
        } catch (Exception e) {
            log.warn("连接测试失败: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public List<ModelConfig> findModelsByProvider(String providerId) {
        return modelConfigRepository.findByProviderIdOrderByCreatedAt(providerId);
    }

    @Override
    public List<ModelConfig> findActiveModelsByProvider(String providerId) {
        ModelProvider provider = providerRepository.findById(providerId).orElse(null);
        if (provider == null || provider.getStatus() != ModelProvider.ProviderStatus.ACTIVE) {
            return List.of();
        }
        return modelConfigRepository.findByProviderIdOrderByCreatedAt(providerId);
    }

    @Override
    public ModelConfig findModelConfig(String providerId, String modelId) {
        return modelConfigRepository.findByProviderIdAndModelId(providerId, modelId).orElse(null);
    }

    @Override
    @Transactional
    public ModelConfig createModelConfig(ModelConfig config) {
        if (modelConfigRepository.existsByProviderIdAndModelId(config.getProviderId(), config.getModelId())) {
            throw new RuntimeException("该供应商下已存在相同模型ID: " + config.getModelId());
        }
        String caps = config.getCapabilities();
        if (caps != null && !caps.isEmpty() && !caps.startsWith("[")) {
            try {
                config.setCapabilities(objectMapper.writeValueAsString(
                        objectMapper.readValue(caps, List.class)));
            } catch (Exception ignored) {}
        }
        return modelConfigRepository.save(config);
    }

    @Override
    @Transactional
    public ModelConfig updateModelConfig(String id, ModelConfig config) {
        ModelConfig existing = modelConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("模型配置不存在: " + id));
        if (config.getName() != null) existing.setName(config.getName());
        if (config.getMaxTokens() != null) existing.setMaxTokens(config.getMaxTokens());
        if (config.getTemperature() != null) existing.setTemperature(config.getTemperature());
        String caps = config.getCapabilities();
        if (caps != null) {
            if (!caps.startsWith("[")) {
                try {
                    existing.setCapabilities(objectMapper.writeValueAsString(
                            objectMapper.readValue(caps, List.class)));
                } catch (Exception ignored) {}
            } else {
                existing.setCapabilities(caps);
            }
        }
        return modelConfigRepository.save(existing);
    }

    @Override
    @Transactional
    public void deleteModelConfig(String id) {
        modelConfigRepository.deleteById(id);
    }
}
