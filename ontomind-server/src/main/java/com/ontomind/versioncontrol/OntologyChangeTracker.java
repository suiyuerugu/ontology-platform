package com.ontomind.versioncontrol;

import com.ontomind.common.exception.BusinessException;
import com.ontomind.ontology.model.ObjectType;
import com.ontomind.ontology.model.LinkType;
import com.ontomind.ontology.model.Ontology;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本体变更追踪器
 * 暂时禁用，因JGit依赖问题
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OntologyChangeTracker {

    private final GitVersionControlService gitVersionControlService;

    // 内存中的变更记录（实际项目中应该持久化到数据库）
    private final Map<String, List<ChangeRecord>> changeHistory = new ConcurrentHashMap<>();
    private final Map<String, OntologySnapshot> ontologySnapshots = new ConcurrentHashMap<>();

    @Data
    @Builder
    public static class ChangeRecord {
        private String changeId;
        private String ontologyId;
        private String userId;
        private ChangeType changeType;
        private String description;
        private Map<String, Object> details;
        private LocalDateTime timestamp;
        private boolean committed;

        public enum ChangeType {
            CREATE, UPDATE, DELETE, MERGE, REVERT
        }
    }

    @Data
    @Builder
    public static class OntologySnapshot {
        private String ontologyId;
        private LocalDateTime timestamp;
        private String version;
        private Map<String, Object> metadata;
        private List<ObjectType> objectTypes;
        private List<LinkType> linkTypes;
    }

    // 所有方法暂时为空实现
}