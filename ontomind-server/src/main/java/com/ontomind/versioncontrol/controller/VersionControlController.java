package com.ontomind.versioncontrol.controller;

import com.ontomind.versioncontrol.GitVersionControlService;
import com.ontomind.common.response.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 版本控制API控制器
 * 暂时禁用，因JGit依赖问题
 */
// @RestController
// @RequestMapping("/api/v1/version-control")
@RequiredArgsConstructor
@Tag(name = "版本控制", description = "本体Git版本控制和变更管理")
public class VersionControlController {

    private final GitVersionControlService gitVersionControlService;

    // 所有端点暂时禁用
}