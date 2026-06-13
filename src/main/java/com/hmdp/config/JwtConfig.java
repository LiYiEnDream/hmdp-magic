package com.hmdp.config;

import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.crypto.SecretKey;
import java.util.Base64;

@Configuration
public class JwtConfig {
    @Value("${jwt.secret}")
    private String secret;

    @Bean
    public SecretKey jwtSecretKwy(){
        // Base64解码
        byte[] keyBytes = Base64.getDecoder().decode(secret);
        //生成符合HMAC- SHA算法规范的密钥对象，同时验证密钥长度是否符合要求
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
