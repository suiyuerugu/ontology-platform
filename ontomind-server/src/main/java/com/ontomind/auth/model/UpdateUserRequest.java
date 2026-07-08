package com.ontomind.auth.model;

import jakarta.validation.constraints.Email;
import lombok.Data;

/**
 * 更新用户请求
 */
@Data
public class UpdateUserRequest {

    @Email(message = "邮箱格式不正确")
    private String email;

    private String role;

    private String status;

    private String tenantId;
}
