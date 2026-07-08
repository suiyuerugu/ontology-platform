package com.ontomind.versioncontrol;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Git版本控制服务
 * 暂时禁用，因JGit依赖问题
 */
@Slf4j
@Service
public class GitVersionControlService {
    // 暂时禁用，因JGit依赖不可用
    // 所有方法返回空值或默认值

    @lombok.Data
    @lombok.Builder
    public static class RepositoryInfo {
        private String repositoryId;
        private String path;
        private LocalDateTime createdAt;
    }

    @lombok.Data
    @lombok.Builder
    public static class CommitResult {
        private String commitId;
        private String message;
        private LocalDateTime timestamp;
    }

    @lombok.Data
    @lombok.Builder
    public static class BranchInfo {
        private String name;
        private String latestCommit;
        private LocalDateTime lastUpdated;
    }

    @lombok.Data
    @lombok.Builder
    public static class MergeResult {
        private MergeStatus status;
        private String message;

        public enum MergeStatus {
            SUCCESS, CONFLICT, FAILED
        }
    }

    @lombok.Data
    @lombok.Builder
    public static class CommitInfo {
        private String id;
        private String author;
        private String message;
        private LocalDateTime timestamp;
    }

    @lombok.Data
    @lombok.Builder
    public static class FileContent {
        private String path;
        private String content;
        private String encoding;
    }

    @lombok.Data
    @lombok.Builder
    public static class DiffResult {
        private String diff;
        private int additions;
        private int deletions;
    }

    @lombok.Data
    @lombok.Builder
    public static class RepositoryStatus {
        private boolean hasChanges;
        private List<String> stagedFiles;
        private List<String> unstagedFiles;
        private List<String> untrackedFiles;
    }
}