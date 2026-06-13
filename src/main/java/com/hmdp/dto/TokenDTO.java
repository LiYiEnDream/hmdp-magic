package com.hmdp.dto;


import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Token响应对象")
public class TokenDTO {
    @Schema(description = "访问令牌",example = "eyJhbGciOiJIUzI1NiJ9...")
    private String accessToken;
    @Schema(description = "刷新令牌",example = "eyJhbGciOiJIUzI1NiJ9...")
    private String refreshToken;
    @Schema(description = "访问令牌过期时间戳",example = "1640000000000")
    private Long expireTime;
    //要不要添加刷新令牌过期时间戳
    @Schema(description = "令牌类型",example = "Bearer")
    private String tokenType = "Bearer";
}
