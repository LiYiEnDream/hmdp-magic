package com.hmdp.limiter.aop;

import com.hmdp.limiter.annotation.RateLimiter;
import com.hmdp.utils.UserHolder;
import com.hmdp.exception.RateLimitException;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import java.lang.reflect.Method;
import java.util.Collections;

@Aspect
@Component
public class RateLimiterAspect {
    @Resource
    private StringRedisTemplate stringRedisTemplate;

    private static final DefaultRedisScript<Long> SLIDING_WINDOW_SCRIPT;

    static{
        SLIDING_WINDOW_SCRIPT = new DefaultRedisScript<>();
        SLIDING_WINDOW_SCRIPT.setLocation(new ClassPathResource("limiter.lua"));
        SLIDING_WINDOW_SCRIPT.setResultType(Long.class);
    }

    @Before("@annotation(rateLimiter)")
    public void doBefore(JoinPoint point, RateLimiter rateLimiter){
        System.out.println("已进入限流切面！！！");
        //获取注解参数
        String key = rateLimiter.key();
        long window = rateLimiter.window();
        long limit = rateLimiter.limit();

        //为不同业务构建对应完整的限流Key
        String fullKey = buildRateLimitKey(point,rateLimiter,key);
        System.out.println("开始执行lua脚本  "+"fullKey="+fullKey);
        //执行限流lua脚本
        Long result = executeSlidingWindowScript(fullKey, window,limit);
        if(result != null && result == 0){
            throw new RateLimitException(rateLimiter.message());
        }



    }

    private String buildRateLimitKey(JoinPoint point,RateLimiter rateLimiter,String baseKey){
        StringBuilder keyBuilder = new StringBuilder(baseKey);
        MethodSignature signature = (MethodSignature) point.getSignature();
        Method method = signature.getMethod();

        //给key添加类名和方法名
        keyBuilder.append(method.getDeclaringClass().getName())
                .append(":")
                .append(method.getName());
        //根据限流类型添加给key添加对应类型的类型标记
        switch (rateLimiter.type()){
            case IP:
                keyBuilder.append(":ip").append(getClientIp());
                break;
            case USER:
                keyBuilder.append(":user").append(getCurrentUserId());
                break;
            case METHOD:
            default:
                //方法级限流使用默认key
                break;
        }

        return keyBuilder.toString();
    }

    /**
     * 滑动窗口限流
     * @param key
     * @param window
     * @param limit
     * @return 当前窗口内请求数量计数（如果被限流返回0）
     */
    public Long executeSlidingWindowScript(String key ,Long window,Long limit){
        long now = System.currentTimeMillis();
        System.out.printf("key:%s,window:%d,limit:%d\n",key,window,limit);
        return stringRedisTemplate.execute(SLIDING_WINDOW_SCRIPT,
                Collections.singletonList(key),
                window.toString(),limit.toString(),Long.toString(now));
    }
    /**
     * 获取客户端IP
     */
    private String getClientIp(){
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return "unknown";
        }
        
        HttpServletRequest request = attributes.getRequest();
        String ip = request.getHeader("x-forwarded-for");
        
        // x-forwarded-for 可能包含多个 IP，取第一个
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)){
            ip = request.getHeader("WL-Proxy-Client-IP");
        }
        if(ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)){
            ip = request.getRemoteAddr();
        }

        return ip != null ? ip : "unknown";
    }

    private String getCurrentUserId(){
        Long userId = UserHolder.getUser().getId();
        if(userId == null ){
            return "anonymous";
        }
        return userId.toString();
    }



}
