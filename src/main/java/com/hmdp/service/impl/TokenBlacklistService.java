package com.hmdp.service.impl;

import com.hmdp.utils.RedisConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class TokenBlacklistService {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    public void addToBlacklist(String jti, long expireTime) {
        try {
            String key = RedisConstants.TOKEN_BLACKLIST_KEY + jti;
            long ttlSeconds = Math.max(expireTime / 1000, 1);
            stringRedisTemplate.opsForValue().set(key, "1", ttlSeconds, TimeUnit.SECONDS);
            log.info("Token 已加入黑名单，jti={},过期时间: {} 秒", jti,ttlSeconds);
        } catch (Exception e) {
            log.error("添加 Token 到黑名单失败", e);
        }
    }

    public boolean isBlacklisted(String jti) {
        try {
            String key = RedisConstants.TOKEN_BLACKLIST_KEY + jti;
            return Boolean.TRUE.equals(stringRedisTemplate.hasKey(key));
        } catch (Exception e) {
            log.error("检查 Token 黑名单状态失败", e);
            return false;
        }
    }
}
