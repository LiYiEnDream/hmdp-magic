package com.hmdp.filter;

import cn.hutool.json.JSONUtil;
import com.hmdp.dto.RefreshTokenRequest;
import com.hmdp.dto.Result;
import com.hmdp.dto.TokenDTO;
import com.hmdp.entity.User;
import com.hmdp.exception.UnauthorizedException;
import com.hmdp.service.IUserService;
import com.hmdp.service.impl.TokenBlacklistService;
import com.hmdp.service.impl.VoucherServiceImpl;
import com.hmdp.utils.JwtUtil;
import com.hmdp.utils.RedisConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

@Slf4j
public class JwtAuthenticationFilter implements Filter {

    private final JwtUtil jwtUtil;
    private final IUserService userService;
    private final StringRedisTemplate stringRedisTemplate;
    private final TokenBlacklistService blacklistService;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    public JwtAuthenticationFilter(JwtUtil jwtUtil, IUserService userService,
                                   StringRedisTemplate stringRedisTemplate,
                                   TokenBlacklistService blacklistService) {
        this.jwtUtil = jwtUtil;
        this.userService = userService;
        this.stringRedisTemplate = stringRedisTemplate;
        this.blacklistService = blacklistService;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;
        String uri = httpRequest.getRequestURI();
        String method = httpRequest.getMethod();

        if ("/auth/token".equals(uri) && "POST".equalsIgnoreCase(method)) {
            handleTokenRefresh(httpRequest, httpResponse);
            return;
        }

        chain.doFilter(request, response);
    }

    private void handleTokenRefresh(HttpServletRequest request, HttpServletResponse response) throws IOException {
        try {
            String body = request.getReader().lines().reduce("", (accumulator, actual) -> accumulator + actual);
            RefreshTokenRequest refreshRequest = JSONUtil.toBean(body, RefreshTokenRequest.class);

            if (refreshRequest == null || refreshRequest.getRefreshToken() == null) {
                writeResponse(response, Result.fail( "缺少 Refresh Token"));
                return;
            }

            String refreshToken = refreshRequest.getRefreshToken();

            jwtUtil.validateRefreshToken(refreshToken);

            Long userId = jwtUtil.getUserIdFromToken(refreshToken);
            String refreshJti = jwtUtil.getJtiFromToken(refreshToken);

            String storedRefreshToken = stringRedisTemplate.opsForValue()
                    .get(RedisConstants.REFRESH_TOKEN_KEY + userId);

            if (storedRefreshToken == null || !storedRefreshToken.equals(refreshToken)) {
                writeResponse(response, Result.fail( "Refresh Token 无效或已被替换"));
                return;
            }

            if (blacklistService.isBlacklisted(refreshJti)) {
                writeResponse(response, Result.fail( "Token 已被吊销"));
                return;
            }

            User user = userService.getById(userId);
            if (user == null) {
                writeResponse(response, Result.fail( "用户不存在"));
                return;
            }
            //刷新令牌轮换
            String newAccessToken = jwtUtil.generateAccessToken(userId);
            String newRefreshToken = jwtUtil.generateRefreshToken(userId);
            //将旧的refreshToken加入黑名单使其立即失效
            blacklistService.addToBlacklist(refreshJti, jwtUtil.getRemainingTime(refreshToken));

            stringRedisTemplate.opsForValue().set(
                    RedisConstants.REFRESH_TOKEN_KEY + userId,
                    newRefreshToken,
                    RedisConstants.REFRESH_TOKEN_TTL,
                    TimeUnit.MINUTES
            );

            Long expireTime = System.currentTimeMillis() + jwtUtil.getRemainingTime(newAccessToken);
            TokenDTO tokenDTO = new TokenDTO(newAccessToken, newRefreshToken, expireTime, "Bearer");

            writeResponse(response, Result.ok(tokenDTO));

        } catch (UnauthorizedException e) {
            log.warn("Token 刷新失败: {}", e.getMessage());
            writeResponse(response, Result.fail( e.getMessage()));
        } catch (Exception e) {
            log.error("Token 刷新异常", e);
            writeResponse(response, Result.fail( "服务器内部错误"));
        }
    }

    private void writeResponse(HttpServletResponse response, Result result) throws IOException {
        response.setStatus(200);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSONUtil.toJsonStr(result));
    }

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {}

    @Override
    public void destroy() {}
}
