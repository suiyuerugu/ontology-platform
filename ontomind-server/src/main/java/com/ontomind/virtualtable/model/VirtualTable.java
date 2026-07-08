package com.ontomind.virtualtable.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

/**
 * 虚拟表实体
 */
@Data
@Entity
@Table(name = "tm_virtual_table")
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VirtualTable {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "tenant_id", nullable = false)
    @Builder.Default
    private String tenantId = "default";

    @Column(name = "datasource_id")
    private String datasourceId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "source_ref_json", columnDefinition = "TEXT")
    private String sourceRefJson;

    @Column(name = "schema_json", columnDefinition = "TEXT")
    private String schemaJson;

    @Column(name = "ontology_mapping_json", columnDefinition = "TEXT")
    private String ontologyMappingJson;

    @Column(name = "refresh_policy", length = 20)
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private RefreshPolicy refreshPolicy = RefreshPolicy.manual;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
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

    public enum RefreshPolicy { realtime, scheduled, manual }
}
