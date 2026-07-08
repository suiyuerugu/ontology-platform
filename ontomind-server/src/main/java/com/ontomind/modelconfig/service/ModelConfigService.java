package com.ontomind.modelconfig.service;

import com.ontomind.modelconfig.model.ModelConfig;
import com.ontomind.modelconfig.model.ModelProvider;

import java.util.List;
import java.util.Optional;

public interface ModelConfigService {
    List<ModelProvider> findAllProviders();
    List<ModelProvider> findActiveProviders();
    Optional<ModelProvider> findFirstActiveProvider();
    ModelProvider findProviderById(String id);
    ModelProvider createProvider(ModelProvider provider);
    ModelProvider updateProvider(String id, ModelProvider provider);
    void deleteProvider(String id);
    boolean testConnection(String id);
    List<ModelConfig> findModelsByProvider(String providerId);
    List<ModelConfig> findActiveModelsByProvider(String providerId);
    ModelConfig findModelConfig(String providerId, String modelId);
    ModelConfig createModelConfig(ModelConfig config);
    ModelConfig updateModelConfig(String id, ModelConfig config);
    void deleteModelConfig(String id);
}
