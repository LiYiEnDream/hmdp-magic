package com.hmdp;

import com.hmdp.utils.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class JwtUtilTest {

    @Autowired
    private JwtUtil jwtUtil;

    @Test
    void testGenerateAndValidateAccessToken() {
        Long userId = 1L;


        String accessToken = jwtUtil.generateAccessToken(userId);
        assertNotNull(accessToken);
        System.out.println("Access Token: " + accessToken);

        jwtUtil.validateAccessToken(accessToken);

        Long extractedUserId = jwtUtil.getUserIdFromToken(accessToken);
        assertEquals(userId, extractedUserId);
        assertEquals("access", jwtUtil.getTokenType(accessToken));
    }

    @Test
    void testGenerateAndValidateRefreshToken() {
        Long userId = 1L;

        String refreshToken = jwtUtil.generateRefreshToken(userId);
        assertNotNull(refreshToken);
        System.out.println("Refresh Token: " + refreshToken);

        jwtUtil.validateRefreshToken(refreshToken);

        Long extractedUserId = jwtUtil.getUserIdFromToken(refreshToken);
        assertEquals(userId, extractedUserId);

        assertEquals("refresh", jwtUtil.getTokenType(refreshToken));
    }

    @Test
    void testInvalidToken() {
        assertThrows(Exception.class, () -> {
            jwtUtil.validateAccessToken("invalid.token.here");
        });
    }

    @Test
    void testGetRemainingTime() {
        String accessToken = jwtUtil.generateAccessToken(1L);
        long remainingTime = jwtUtil.getRemainingTime(accessToken);
        assertTrue(remainingTime > 0);
        System.out.println("剩余时间: " + remainingTime / 1000 / 60 + " 分钟");
    }
}

