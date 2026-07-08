package com.ontomind.auth.service.impl;

import com.ontomind.auth.model.CreateUserRequest;
import com.ontomind.auth.model.UpdateUserRequest;
import com.ontomind.auth.model.User;
import com.ontomind.auth.model.UserDTO;
import com.ontomind.auth.repository.UserRepository;
import com.ontomind.auth.service.UserService;
import com.ontomind.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Optional;

/**
 * 用户管理服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.default-tenant-id:default}")
    private String defaultTenantId;

    @Override
    public Page<UserDTO> getUsers(String keyword, Pageable pageable) {
        Page<User> users;
        if (StringUtils.hasText(keyword)) {
            users = userRepository.findByUsernameContainingOrEmailContaining(keyword, keyword, pageable);
        } else {
            users = userRepository.findAll(pageable);
        }
        return users.map(this::toDTO);
    }

    @Override
    public UserDTO getUserById(String id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new BusinessException("用户不存在"));
        return toDTO(user);
    }

    @Override
    @Transactional
    public UserDTO createUser(CreateUserRequest request) {
        log.info("创建用户: {}", request.getUsername());

        if (userRepository.existsByUsername(request.getUsername())) {
            throw new BusinessException("用户名已存在");
        }

        if (request.getEmail() != null && userRepository.existsByEmail(request.getEmail())) {
            throw new BusinessException("邮箱已被使用");
        }

        User.UserRole role = parseRole(request.getRole());

        User user = new User();
        user.setUsername(request.getUsername());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setEmail(request.getEmail());
        user.setRole(role);
        user.setTenantId(StringUtils.hasText(request.getTenantId()) ? request.getTenantId() : defaultTenantId);
        user.setStatus(User.UserStatus.ACTIVE);

        userRepository.save(user);
        log.info("用户创建成功: {}", user.getUsername());
        return toDTO(user);
    }

    @Override
    @Transactional
    public UserDTO updateUser(String id, UpdateUserRequest request) {
        log.info("更新用户: {}", id);

        User user = userRepository.findById(id)
                .orElseThrow(() -> new BusinessException("用户不存在"));

        if (request.getEmail() != null) {
            Optional<User> existingUser = userRepository.findByEmail(request.getEmail());
            if (existingUser.isPresent() && !existingUser.get().getId().equals(id)) {
                throw new BusinessException("邮箱已被使用");
            }
            user.setEmail(request.getEmail());
        }

        if (StringUtils.hasText(request.getRole())) {
            user.setRole(parseRole(request.getRole()));
        }

        if (StringUtils.hasText(request.getStatus())) {
            try {
                user.setStatus(User.UserStatus.valueOf(request.getStatus().toUpperCase()));
            } catch (IllegalArgumentException e) {
                throw new BusinessException("无效的状态: " + request.getStatus());
            }
        }

        if (StringUtils.hasText(request.getTenantId())) {
            user.setTenantId(request.getTenantId());
        }

        userRepository.save(user);
        log.info("用户更新成功: {}", user.getUsername());
        return toDTO(user);
    }

    @Override
    @Transactional
    public void deleteUser(String id) {
        log.info("删除用户: {}", id);

        User user = userRepository.findById(id)
                .orElseThrow(() -> new BusinessException("用户不存在"));

        if ("admin".equalsIgnoreCase(user.getUsername())) {
            throw new BusinessException("不能删除admin用户");
        }

        userRepository.delete(user);
        log.info("用户删除成功: {}", user.getUsername());
    }

    @Override
    @Transactional
    public void resetPassword(String id, String newPassword) {
        log.info("重置用户密码: {}", id);

        User user = userRepository.findById(id)
                .orElseThrow(() -> new BusinessException("用户不存在"));

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        log.info("用户密码重置成功: {}", user.getUsername());
    }

    private User.UserRole parseRole(String role) {
        if (!StringUtils.hasText(role)) {
            throw new BusinessException("角色不能为空");
        }
        try {
            return User.UserRole.valueOf(role.toUpperCase().replace(' ', '_'));
        } catch (IllegalArgumentException e) {
            throw new BusinessException("无效的角色: " + role + "，有效角色: ADMIN, DATA_ENGINEER, BUSINESS_ANALYST, DOMAIN_EXPERT, VIEWER");
        }
    }

    private UserDTO toDTO(User user) {
        UserDTO dto = new UserDTO();
        dto.setId(user.getId());
        dto.setUsername(user.getUsername());
        dto.setEmail(user.getEmail());
        dto.setRole(user.getRole().name().toLowerCase());
        dto.setTenantId(user.getTenantId());
        dto.setStatus(user.getStatus().name().toLowerCase());
        dto.setCreatedAt(user.getCreatedAt());
        dto.setUpdatedAt(user.getUpdatedAt());
        return dto;
    }
}
