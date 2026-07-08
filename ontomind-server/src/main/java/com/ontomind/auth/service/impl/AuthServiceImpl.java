package com.ontomind.auth.service.impl;

import com.ontomind.auth.model.LoginRequest;
import com.ontomind.auth.model.LoginResponse;
import com.ontomind.auth.model.RegisterRequest;
import com.ontomind.auth.model.User;
import com.ontomind.auth.repository.UserRepository;
import com.ontomind.auth.service.AuthService;
import com.ontomind.common.exception.BusinessException;
import com.ontomind.common.security.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 认证服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;

    @Value("${app.default-tenant-id:default}")
    private String defaultTenantId;

    @Override
    public LoginResponse login(LoginRequest request) {
        log.info("用户登录: {}", request.getUsername());

        User user = userRepository.findByUsername(request.getUsername())
                .orElseThrow(() -> new BusinessException("用户名或密码错误"));

        if (user.getStatus() != User.UserStatus.ACTIVE) {
            throw new BusinessException("账号已被禁用");
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new BusinessException("用户名或密码错误");
        }

        String token = jwtTokenProvider.generateToken(
                user.getUsername(), user.getRole().name().toLowerCase(), user.getTenantId());

        log.info("用户登录成功: {}", user.getUsername());
        return LoginResponse.builder()
                .token(token)
                .username(user.getUsername())
                .role(user.getRole().name().toLowerCase())
                .tenantId(user.getTenantId())
                .build();
    }

    @Override
    @Transactional
    public void register(RegisterRequest request) {
        log.info("用户注册: {}", request.getUsername());

        if (userRepository.existsByUsername(request.getUsername())) {
            throw new BusinessException("用户名已存在");
        }

        if (request.getEmail() != null && userRepository.existsByEmail(request.getEmail())) {
            throw new BusinessException("邮箱已被注册");
        }

        // 验证角色合法性
        String role = request.getRole();
        if (role == null || role.trim().isEmpty()) {
            throw new BusinessException("角色不能为空");
        }

        User user = new User();
        user.setUsername(request.getUsername());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setEmail(request.getEmail());
        // 转换角色字符串为枚举
        User.UserRole userRole;
        try {
            userRole = User.UserRole.valueOf(role.toUpperCase().replace(' ', '_'));
        } catch (IllegalArgumentException e) {
            throw new BusinessException("无效的角色: " + role + "，有效角色: ADMIN, DATA_ENGINEER, BUSINESS_ANALYST, DOMAIN_EXPERT, VIEWER");
        }
        user.setRole(userRole);
        user.setTenantId(defaultTenantId);
        user.setStatus(User.UserStatus.ACTIVE);

        userRepository.save(user);
        log.info("用户注册成功: {}", user.getUsername());
    }
}
