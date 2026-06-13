package com.hmdp.config;

import com.hmdp.filter.JwtAuthenticationFilter;
import com.hmdp.interceptor.JwtAuthorizationInterceptor;
import com.hmdp.service.IUserService;
import com.hmdp.service.impl.TokenBlacklistService;
import com.hmdp.utils.JwtUtil;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.annotation.Resource;

@Configuration
public class MvcConfig implements WebMvcConfigurer {
    
    @Resource
    private JwtUtil jwtUtil;
    @Resource
    private IUserService userService;
    @Resource
    private TokenBlacklistService blacklistService;
    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(jwtAuthorizationInterceptor())
                .addPathPatterns("/**")
                .order(1);
    }

    @Bean
    public JwtAuthorizationInterceptor jwtAuthorizationInterceptor() {
        return new JwtAuthorizationInterceptor(jwtUtil, userService, blacklistService);
    }

    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtAuthenticationFilter() {
        FilterRegistrationBean<JwtAuthenticationFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new JwtAuthenticationFilter(jwtUtil, userService, stringRedisTemplate, blacklistService));
        registration.addUrlPatterns("/*");
        registration.setName("jwtAuthenticationFilter");
        registration.setOrder(0);
        return registration;
    }
}
