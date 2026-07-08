package com.ontomind.modelconfig.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "tm_model_provider")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ModelProvider {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ProviderType type;

    @Column(nullable = false)
    private String apiUrl;

    @Column(name = "api_key")
    private String apiKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private ProviderStatus status = ProviderStatus.ACTIVE;

    @Transient
    private java.util.List<com.ontomind.modelconfig.model.ModelConfig> models;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public enum ProviderType {
        DEEPSEEK, QWEN, OPENAI, ZHIPU, CUSTOM;

        @com.fasterxml.jackson.annotation.JsonCreator
        public static ProviderType fromValue(String value) {
            if (value == null || value.isBlank()) {
                return CUSTOM;
            }
            return ProviderType.valueOf(value.trim().toUpperCase());
        }
    }

    public enum ProviderStatus {
        ACTIVE, INACTIVE;

        @com.fasterxml.jackson.annotation.JsonCreator
        public static ProviderStatus fromValue(String value) {
            if (value == null || value.isBlank()) {
                return ACTIVE;
            }
            return ProviderStatus.valueOf(value.trim().toUpperCase());
        }
    }
}
