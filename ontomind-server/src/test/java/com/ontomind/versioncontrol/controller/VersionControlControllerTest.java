package com.ontomind.versioncontrol.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.versioncontrol.GitVersionControlService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * VersionControlController 单元测试
 */
@WebMvcTest(VersionControlController.class)
class VersionControlControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private GitVersionControlService gitVersionControlService;

    private GitVersionControlService.RepositoryInfo mockRepositoryInfo;
    private GitVersionControlService.CommitResult mockCommitResult;
    private GitVersionControlService.BranchInfo mockBranchInfo;
    private GitVersionControlService.MergeResult mockMergeResult;
    private GitVersionControlService.CommitInfo mockCommitInfo;
    private GitVersionControlService.FileContent mockFileContent;
    private GitVersionControlService.DiffResult mockDiffResult;
    private GitVersionControlService.RepositoryStatus mockRepositoryStatus;

    @BeforeEach
    void setUp() {
        // 初始化模拟对象
        mockRepositoryInfo = GitVersionControlService.RepositoryInfo.builder()
                .ontologyId("test-ontology")
                .repositoryPath("/repos/ontologies/test-ontology")
                .initialized(true)
                .headCommit("abc123")
                .message("Repository initialized successfully")
                .createdAt(LocalDateTime.now())
                .build();

        mockCommitResult = GitVersionControlService.CommitResult.builder()
                .ontologyId("test-ontology")
                .committed(true)
                .commitId("commit-123")
                .commitMessage("Initial commit")
                .author("Test User")
                .authorEmail("test@example.com")
                .message("Commit successful")
                .build();

        mockBranchInfo = GitVersionControlService.BranchInfo.builder()
                .ontologyId("test-ontology")
                .branchName("feature-branch")
                .created(true)
                .headCommit("branch-commit")
                .sourceBranch("main")
                .message("Branch created successfully")
                .build();

        mockMergeResult = GitVersionControlService.MergeResult.builder()
                .ontologyId("test-ontology")
                .sourceBranch("feature-branch")
                .targetBranch("main")
                .status(GitVersionControlService.MergeResult.MergeStatus.SUCCESS)
                .message("Merge completed successfully")
                .conflicts(Arrays.asList())
                .build();

        mockCommitInfo = GitVersionControlService.CommitInfo.builder()
                .commitId("commit-123")
                .shortCommitId("abc123")
                .message("Initial commit")
                .author("Test User")
                .authorEmail("test@example.com")
                .parentCount(0)
                .build();

        mockFileContent = GitVersionControlService.FileContent.builder()
                .ontologyId("test-ontology")
                .commitId("commit-123")
                .filePath("ontology.json")
                .content("{\"test\": \"content\"}")
                .size(20)
                .encoding("UTF-8")
                .build();

        mockDiffResult = GitVersionControlService.DiffResult.builder()
                .ontologyId("test-ontology")
                .commitId1("commit-123")
                .commitId2("commit-456")
                .filePath("ontology.json")
                .diffLines(Arrays.asList("Line 1: -old +new"))
                .changed(true)
                .changeCount(1)
                .build();

        mockRepositoryStatus = GitVersionControlService.RepositoryStatus.builder()
                .ontologyId("test-ontology")
                .currentBranch("main")
                .hasUncommittedChanges(false)
                .addedFiles(Arrays.asList())
                .changedFiles(Arrays.asList())
                .removedFiles(Arrays.asList())
                .conflictingFiles(Arrays.asList())
                .missingFiles(Arrays.asList())
                .modifiedFiles(Arrays.asList())
                .untrackedFiles(Arrays.asList())
                .recentCommits(Arrays.asList(mockCommitInfo))
                .build();
    }

    @Test
    void testInitializeRepository() throws Exception {
        Mockito.when(gitVersionControlService.initializeRepository(
                eq("test-ontology"), anyString()))
                .thenReturn(mockRepositoryInfo);

        Map<String, Object> request = new HashMap<>();
        request.put("initialContent", "{}");

        mockMvc.perform(post("/api/v1/version-control/test-ontology/initialize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.ontologyId").value("test-ontology"))
                .andExpect(jsonPath("$.data.initialized").value(true))
                .andExpect(jsonPath("$.data.headCommit").value("abc123"));
    }

    @Test
    void testCommitChanges() throws Exception {
        Mockito.when(gitVersionControlService.commitChanges(
                eq("test-ontology"), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(mockCommitResult);

        Map<String, Object> request = new HashMap<>();
        request.put("changes", "{\"updated\": \"content\"}");
        request.put("commitMessage", "Test commit");
        request.put("authorName", "Test User");
        request.put("authorEmail", "test@example.com");

        mockMvc.perform(post("/api/v1/version-control/test-ontology/commit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.committed").value(true))
                .andExpect(jsonPath("$.data.commitId").value("commit-123"))
                .andExpect(jsonPath("$.data.author").value("Test User"));
    }

    @Test
    void testCreateBranch() throws Exception {
        Mockito.when(gitVersionControlService.createBranch(
                eq("test-ontology"), eq("feature-branch"), anyString()))
                .thenReturn(mockBranchInfo);

        Map<String, Object> request = new HashMap<>();
        request.put("branchName", "feature-branch");
        request.put("sourceBranch", "main");

        mockMvc.perform(post("/api/v1/version-control/test-ontology/branches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.branchName").value("feature-branch"))
                .andExpect(jsonPath("$.data.created").value(true));
    }

    @Test
    void testCheckoutBranch() throws Exception {
        Mockito.when(gitVersionControlService.checkoutBranch(
                eq("test-ontology"), eq("feature-branch")))
                .thenReturn(mockBranchInfo);

        Map<String, Object> request = new HashMap<>();
        request.put("branchName", "feature-branch");

        mockMvc.perform(put("/api/v1/version-control/test-ontology/checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.checkedOut").value(true));
    }

    @Test
    void testMergeBranches() throws Exception {
        Mockito.when(gitVersionControlService.mergeBranches(
                eq("test-ontology"), eq("feature-branch"), eq("main")))
                .thenReturn(mockMergeResult);

        Map<String, Object> request = new HashMap<>();
        request.put("sourceBranch", "feature-branch");
        request.put("targetBranch", "main");

        mockMvc.perform(post("/api/v1/version-control/test-ontology/merge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("SUCCESS"))
                .andExpect(jsonPath("$.data.message").value("Merge completed successfully"));
    }

    @Test
    void testGetCommitHistory() throws Exception {
        List<GitVersionControlService.CommitInfo> commits = Arrays.asList(mockCommitInfo);
        Mockito.when(gitVersionControlService.getCommitHistory(
                eq("test-ontology"), anyString(), anyInt()))
                .thenReturn(commits);

        mockMvc.perform(get("/api/v1/version-control/test-ontology/commits")
                        .param("branch", "main")
                        .param("limit", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].commitId").value("commit-123"))
                .andExpect(jsonPath("$.data[0].author").value("Test User"));
    }

    @Test
    void testGetFileAtRevision() throws Exception {
        Mockito.when(gitVersionControlService.getFileAtRevision(
                eq("test-ontology"), eq("commit-123"), anyString()))
                .thenReturn(mockFileContent);

        mockMvc.perform(get("/api/v1/version-control/test-ontology/file")
                        .param("commitId", "commit-123")
                        .param("filePath", "ontology.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.content").value("{\"test\": \"content\"}"))
                .andExpect(jsonPath("$.data.size").value(20));
    }

    @Test
    void testDiffVersions() throws Exception {
        Mockito.when(gitVersionControlService.diffVersions(
                eq("test-ontology"), eq("commit-123"), eq("commit-456"), anyString()))
                .thenReturn(mockDiffResult);

        mockMvc.perform(get("/api/v1/version-control/test-ontology/diff")
                        .param("commitId1", "commit-123")
                        .param("commitId2", "commit-456")
                        .param("filePath", "ontology.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.changed").value(true))
                .andExpect(jsonPath("$.data.changeCount").value(1));
    }

    @Test
    void testGetRepositoryStatus() throws Exception {
        Mockito.when(gitVersionControlService.getRepositoryStatus(eq("test-ontology")))
                .thenReturn(mockRepositoryStatus);

        mockMvc.perform(get("/api/v1/version-control/test-ontology/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.currentBranch").value("main"))
                .andExpect(jsonPath("$.data.hasUncommittedChanges").value(false));
    }

    @Test
    void testDeleteRepository() throws Exception {
        mockMvc.perform(delete("/api/v1/version-control/test-ontology"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        Mockito.verify(gitVersionControlService, Mockito.times(1))
                .deleteRepository("test-ontology");
    }
}