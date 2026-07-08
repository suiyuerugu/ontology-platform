package com.ontomind.modelconfig.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "tm_model_config", uniqueConstraints = {
        @UniqueConstraint(name = "uq_model_config_provider_model", columnNames = {"provider_id", "model_id"})
})
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ModelConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "provider_id", nullable = false)
    private String providerId;

    @Column(name = "model_id", nullable = false)
    private String modelId;

    private String name;

    @Column(name = "max_tokens")
    @Builder.Default
    private Integer maxTokens = 16384;

    @Builder.Default
    private Double temperature = 0.7;

    @Column(columnDefinition = "TEXT")
    private String capabilities;

    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
