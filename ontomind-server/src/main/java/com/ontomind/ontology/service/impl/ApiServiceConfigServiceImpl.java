package com.ontomind.ontology.service.impl;

import com.ontomind.common.exception.BusinessException;
import com.ontomind.ontology.model.ApiServiceConfig;
import com.ontomind.ontology.repository.ApiServiceConfigRepository;
import com.ontomind.ontology.service.ApiServiceConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ApiServiceConfigServiceImpl implements ApiServiceConfigService {

    private final ApiServiceConfigRepository repository;

    @Override
    public List<ApiServiceConfig> findAll() {
        return repository.findByTenantId("default");
    }

    @Override
    public ApiServiceConfig findById(String id) {
        return repository.findById(id)
                .orElseThrow(() -> new BusinessException("API 服务配置不存在: " + id));
    }

    @Override
    @Transactional
    public ApiServiceConfig create(ApiServiceConfig config) {
        config.setId(null);
        config.setTenantId("default");
        return repository.save(config);
    }

    @Override
    @Transactional
    public ApiServiceConfig update(String id, ApiServiceConfig config) {
        ApiServiceConfig existing = findById(id);
        existing.setName(config.getName());
        existing.setOntologyId(config.getOntologyId());
        existing.setBaseUrl(config.getBaseUrl());
        existing.setApiType(config.getApiType());
        existing.setEnabled(config.getEnabled());
        existing.setMaxQueryLimit(config.getMaxQueryLimit());
        existing.setTimeout(config.getTimeout());
        existing.setAuthEnabled(config.getAuthEnabled());
        existing.setAuthToken(config.getAuthToken());
        existing.setDescription(config.getDescription());
        return repository.save(existing);
    }

    @Override
    @Transactional
    public void delete(String id) {
        if (!repository.existsById(id)) {
            throw new BusinessException("API 服务配置不存在: " + id);
        }
        repository.deleteById(id);
    }
}
