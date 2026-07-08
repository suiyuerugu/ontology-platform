package com.ontomind.modelconfig.repository;

import com.ontomind.modelconfig.model.ModelConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ModelConfigRepository extends JpaRepository<ModelConfig, String> {
    List<ModelConfig> findByProviderIdOrderByCreatedAt(String providerId);
    boolean existsByProviderIdAndModelId(String providerId, String modelId);
    Optional<ModelConfig> findByProviderIdAndModelId(String providerId, String modelId);
}
