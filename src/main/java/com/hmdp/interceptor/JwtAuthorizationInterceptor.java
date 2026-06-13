
package com.hmdp.interceptor;

import com.hmdp.dto.UserDTO;
import com.hmdp.entity.User;
import com.hmdp.exception.UnauthorizedException;
import com.hmdp.service.IUserService;
import com.hmdp.service.impl.TokenBlacklistService;
import com.hmdp.utils.JwtUtil;
import com.hmdp.utils.UserHolder;
import cn.hutool.core.bean.BeanUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;

@Slf4j
public class JwtAuthorizationInterceptor implements HandlerInterceptor {

    private final JwtUtil jwtUtil;
    private final IUserService userService;
    private final TokenBlacklistService blacklistService;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    private static final List<String> EXCLUDE_PATHS = List.of(
            "/user/code",
            "/user/login",
            "/auth/token",
            "/blog/**",
            "/shop/**",
            "/shop-type/**",
            "/voucher/**",
           // "/voucher-order/seckill/**",//测试秒杀接口的滑动窗口可启用
            "/upload/**",
            "/doc.html",
            "/swagger-resources/**",
            "/webjars/**",
            "/v3/api-docs/**"
    );

    public JwtAuthorizationInterceptor(JwtUtil jwtUtil, IUserService userService,
                                       TokenBlacklistService blacklistService) {
        this.jwtUtil = jwtUtil;
        this.userService = userService;
        this.blacklistService = blacklistService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String uri = request.getRequestURI();
        
        for (String pattern : EXCLUDE_PATHS) {
            if (pathMatcher.match(pattern, uri)) {
                return true;
            }
        }

        String authHeader = request.getHeader("Authorization");
        
        try {
            String token = jwtUtil.extractAndValidateBearerToken(authHeader);
            
            String jti = jwtUtil.getJtiFromToken(token);
            if (blacklistService.isBlacklisted(jti)) {
                throw new UnauthorizedException("Token 已被吊销");
            }
            
            jwtUtil.validateAccessToken(token);
            
            Long userId = jwtUtil.getUserIdFromToken(token);
            
            User user = userService.getById(userId);
            if (user == null) {
                throw new UnauthorizedException("用户不存在");
            }
            
            UserDTO userDTO = BeanUtil.copyProperties(user, UserDTO.class);
            UserHolder.saveUser(userDTO);
            
            log.debug("用户认证成功: userId={}, uri={}", userId, uri);
            return true;
            
        } catch (UnauthorizedException e) {
            log.warn("认证失败: uri={}, reason={}", uri, e.getMessage());
            response.setStatus(401);
            response.setContentType("application/json;charset=UTF-8");
            try {
                response.getWriter().write("{\"code\":401,\"success\":false,\"errorMsg\":\"" + e.getMessage() + "\"}");
            } catch (Exception ex) {
                log.error("写入响应失败", ex);
            }
            return false;
        } catch (Exception e) {
            log.error("认证异常: uri={}", uri, e);
            response.setStatus(500);
            response.setContentType("application/json;charset=UTF-8");
            try {
                response.getWriter().write("{\"code\":500,\"success\":false,\"errorMsg\":\"服务器内部错误\"}");
            } catch (Exception ex) {
                log.error("写入响应失败", ex);
            }
            return false;
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        UserHolder.removeUser();
    }
}
