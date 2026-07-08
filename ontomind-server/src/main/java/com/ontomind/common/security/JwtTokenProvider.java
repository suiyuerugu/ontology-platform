package com.ontomind.common.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;
import com.ontomind.common.exception.BusinessException;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

/**
 * JWT 工具类：生成、解析、验证 Token
 */
@Slf4j
@Component
public class JwtTokenProvider {

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    @Value("${app.jwt.expiration-ms}")
    private long jwtExpirationMs;

    @Value("${app.jwt.issuer}")
    private String jwtIssuer;

    /**
     * 获取签名密钥
     */
    private SecretKey getSigningKey() {
        byte[] keyBytes = Base64.getDecoder().decode(jwtSecret);
        return Keys.hmacShaKeyFor(keyBytes);
    }

    /**
     * 生成 JWT Token
     *
     * @param username 用户名
     * @param role     角色
     * @param tenantId 租户ID
     * @return JWT Token 字符串
     */
    public String generateToken(String username, String role, String tenantId) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + jwtExpirationMs);

        return Jwts.builder()
                .subject(username)
                .issuer(jwtIssuer)
                .issuedAt(now)
                .expiration(expiryDate)
                .claim("role", role)
                .claim("tenantId", tenantId)
                .signWith(getSigningKey(), Jwts.SIG.HS512)
                .compact();
    }

    /**
     * 从 Token 中获取用户名
     *
     * @param token JWT Token
     * @return 用户名
     */
    public String getUsernameFromToken(String token) {
        if (!validateToken(token)) {
            throw new BusinessException("无效的JWT令牌");
        }
        Claims claims = parseToken(token);
        return claims.getSubject();
    }

    /**
     * 从 Token 中获取角色
     *
     * @param token JWT Token
     * @return 角色
     */
    public String getRoleFromToken(String token) {
        if (!validateToken(token)) {
            throw new BusinessException("无效的JWT令牌");
        }
        Claims claims = parseToken(token);
        return claims.get("role", String.class);
    }

    /**
     * 从 Token 中获取租户ID
     *
     * @param token JWT Token
     * @return 租户ID
     */
    public String getTenantIdFromToken(String token) {
        if (!validateToken(token)) {
            throw new BusinessException("无效的JWT令牌");
        }
        Claims claims = parseToken(token);
        return claims.get("tenantId", String.class);
    }

    /**
     * 验证 Token 是否有效
     *
     * @param token JWT Token
     * @return 是否有效
     */
    public boolean validateToken(String token) {
        try {
            parseToken(token);
            return true;
        } catch (SecurityException e) {
            log.error("JWT 签名无效: {}", e.getMessage());
        } catch (MalformedJwtException e) {
            log.error("JWT 格式无效: {}", e.getMessage());
        } catch (ExpiredJwtException e) {
            log.error("JWT 已过期: {}", e.getMessage());
        } catch (UnsupportedJwtException e) {
            log.error("JWT 不支持: {}", e.getMessage());
        } catch (IllegalArgumentException e) {
            log.error("JWT 为空: {}", e.getMessage());
        }
        return false;
    }

    /**
     * 解析 Token
     *
     * @param token JWT Token
     * @return Claims
     */
    private Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
