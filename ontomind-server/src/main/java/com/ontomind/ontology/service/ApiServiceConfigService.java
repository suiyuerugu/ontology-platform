package com.ontomind.ontology.service;

import com.ontomind.ontology.model.ApiServiceConfig;

import java.util.List;

public interface ApiServiceConfigService {

    List<ApiServiceConfig> findAll();

    ApiServiceConfig findById(String id);

    ApiServiceConfig create(ApiServiceConfig config);

    ApiServiceConfig update(String id, ApiServiceConfig config);

    void delete(String id);
}
