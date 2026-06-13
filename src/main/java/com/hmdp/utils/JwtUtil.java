package com.hmdp.utils;

import cn.hutool.core.util.IdUtil;
import com.hmdp.exception.UnauthorizedException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.SignatureException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import javax.crypto.SecretKey;
import java.util.Date;
import java.util.UUID;

@Slf4j
@Component
public class JwtUtil {

    @Resource
    private SecretKey jwtSecretKey;

    @Value("${jwt.access-token-expire:30}")
    private long accessTokenExpire;

    @Value("${jwt.refresh-token-expire:7200}")
    private long refreshTokenExpire;

    public String generateAccessToken(Long userId) {
        String jti = UUID.randomUUID().toString().replace("-", "");
        return Jwts.builder()
                .id(jti)
                .subject(userId.toString())
                .claim("type", "access")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + accessTokenExpire * 60 * 1000))
                .signWith(jwtSecretKey)
                .compact();
    }

    public String generateRefreshToken(Long userId) {
        String jti = UUID.randomUUID().toString().replace("-", "");
        return Jwts.builder()
                .id(jti)
                .subject(userId.toString())
                .claim("type", "refresh")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + refreshTokenExpire * 60 * 1000))
                .signWith(jwtSecretKey)
                .compact();
    }

    public Claims parseToken(String token) {
        try {
            return Jwts.parser()
                    .verifyWith(jwtSecretKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (SignatureException e) {
            log.error("Token 签名验证失败: {}", e.getMessage());
            throw new UnauthorizedException("Token 签名无效");
        } catch (io.jsonwebtoken.ExpiredJwtException e) {
            log.warn("Token 已过期: {}", e.getMessage());
            throw new UnauthorizedException("Token 已过期，请重新登录");
        } catch (io.jsonwebtoken.MalformedJwtException e) {
            log.error("Token 格式错误: {}", e.getMessage());
            throw new UnauthorizedException("Token 格式错误");
        } catch (Exception e) {
            log.error("Token 解析失败: {}", e.getMessage());
            throw new UnauthorizedException("Token 无效");
        }
    }

    public boolean isTokenExpired(String token) {
        try {
            Claims claims = parseToken(token);
            return claims.getExpiration().before(new Date());
        } catch (Exception e) {
            return true;
        }
    }

    public Long getUserIdFromToken(String token) {
        try {
            Claims claims = parseToken(token);
            return Long.parseLong(claims.getSubject());
        } catch (NumberFormatException e) {
            log.error("从 Token 中获取用户ID失败", e);
            throw new UnauthorizedException("Token 中的用户ID格式错误");
        }
    }

    public String getJtiFromToken(String token) {
        try {
            Claims claims = parseToken(token);
            return claims.getId();
        } catch (Exception e) {
            log.error("从 Token 中获取 JTI 失败", e);
            throw new UnauthorizedException("Token 中的 JTI 信息缺失");
        }
    }

    public String getTokenType(String token) {
        try {
            Claims claims = parseToken(token);
            return claims.get("type", String.class);
        } catch (Exception e) {
            log.error("从 Token 中获取类型失败", e);
            throw new UnauthorizedException("Token 类型信息缺失");
        }
    }

    public void validateAccessToken(String token) {
        if (token == null || token.trim().isEmpty()) {
            throw new UnauthorizedException("Token 不能为空");
        }
        
        Claims claims = parseToken(token);
        String type = claims.get("type", String.class);
        
        if (!"access".equals(type)) {
            log.warn("Token 类型错误: expected=access, actual={}", type);
            throw new UnauthorizedException("无效的 Access Token");
        }
        
        Date expiration = claims.getExpiration();
        if (expiration.before(new Date())) {
            throw new UnauthorizedException("Access Token 已过期");
        }
    }

    public void validateRefreshToken(String token) {
        if (token == null || token.trim().isEmpty()) {
            throw new UnauthorizedException("Refresh Token 不能为空");
        }
        
        Claims claims = parseToken(token);
        String type = claims.get("type", String.class);
        
        if (!"refresh".equals(type)) {
            log.warn("Token 类型错误: expected=refresh, actual={}", type);
            throw new UnauthorizedException("无效的 Refresh Token");
        }
        
        Date expiration = claims.getExpiration();
        if (expiration.before(new Date())) {
            throw new UnauthorizedException("Refresh Token 已过期，请重新登录");
        }
    }

    public Date getExpirationDateFromToken(String token) {
        try {
            Claims claims = parseToken(token);
            return claims.getExpiration();
        } catch (Exception e) {
            log.error("从 Token 中获取过期时间失败", e);
            return null;
        }
    }

    public long getRemainingTime(String token) {
        try {
            Date expiration = getExpirationDateFromToken(token);
            if (expiration != null) {
                long remaining = expiration.getTime() - System.currentTimeMillis();
                return Math.max(remaining, 0);
            }
            return 0;
        } catch (Exception e) {
            return 0;
        }
    }

    public boolean isTokenValid(String token, Long userId) {
        try {
            Claims claims = parseToken(token);
            Long tokenUserId = Long.parseLong(claims.getSubject());
            Date expiration = claims.getExpiration();
            
            return tokenUserId.equals(userId) && expiration.after(new Date());
        } catch (Exception e) {
            log.debug("Token 验证失败: {}", e.getMessage());
            return false;
        }
    }

    public String extractAndValidateBearerToken(String authHeader) {
        if (authHeader == null || authHeader.trim().isEmpty()) {
            throw new UnauthorizedException("缺少认证信息");
        }
        
        if (!authHeader.startsWith("Bearer ")) {
            throw new UnauthorizedException("认证格式错误，应为 Bearer Token");
        }
        
        String token = authHeader.substring(7).trim();
        if (token.isEmpty()) {
            throw new UnauthorizedException("Token 不能为空");
        }
        
        return token;
    }
}
