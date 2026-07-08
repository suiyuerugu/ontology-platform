package com.ontomind.modelconfig.repository;

import com.ontomind.modelconfig.model.ModelProvider;
import com.ontomind.modelconfig.model.ModelProvider.ProviderStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ModelProviderRepository extends JpaRepository<ModelProvider, String> {
    List<ModelProvider> findAllByOrderByCreatedAtDesc();
    List<ModelProvider> findByStatusOrderByCreatedAtDesc(ProviderStatus status);
    Optional<ModelProvider> findFirstByStatusOrderByCreatedAtDesc(ProviderStatus status);
}
