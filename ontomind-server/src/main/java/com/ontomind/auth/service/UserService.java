package com.ontomind.auth.service;

import com.ontomind.auth.model.CreateUserRequest;
import com.ontomind.auth.model.UpdateUserRequest;
import com.ontomind.auth.model.UserDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * 用户管理服务接口
 */
public interface UserService {

    /**
     * 分页查询用户列表
     */
    Page<UserDTO> getUsers(String keyword, Pageable pageable);

    /**
     * 获取用户详情
     */
    UserDTO getUserById(String id);

    /**
     * 创建用户
     */
    UserDTO createUser(CreateUserRequest request);

    /**
     * 更新用户
     */
    UserDTO updateUser(String id, UpdateUserRequest request);

    /**
     * 删除用户
     */
    void deleteUser(String id);

    /**
     * 重置密码
     */
    void resetPassword(String id, String newPassword);
}
