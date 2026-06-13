package com.hmdp.limiter.annotation;

import java.lang.annotation.*;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RateLimiter {
    /**
     * 限流key前缀
     */
    String key() default "rate_limit:";
    /**
     * 时间窗口大小（秒）
     */
    int window() default 10;
    /**
     * 时间窗口内最大访问次数
     */
    int limit() default 20;
    /**
     * 错误提示
     */
    String message() default "系统繁忙，请稍后尝试";

    LimitType type() default LimitType.METHOD;

    enum LimitType {
        /**
         * 默认策略，以方法为维度进行限流
         */
        METHOD,
         /**
         * 根据请求IP进行限流
         */
         IP,
        /**
         * 根据用户进行限流
         */
        USER,
        /**
         * 全局接口限流
         */

        GLOBAL
    }
}
