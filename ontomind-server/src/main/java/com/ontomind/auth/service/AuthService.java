package com.ontomind.auth.service;

import com.ontomind.auth.model.LoginRequest;
import com.ontomind.auth.model.LoginResponse;
import com.ontomind.auth.model.RegisterRequest;

/**
 * 认证服务接口
 */
public interface AuthService {

    /**
     * 用户登录
     */
    LoginResponse login(LoginRequest request);

    /**
     * 用户注册
     */
    void register(RegisterRequest request);
}
