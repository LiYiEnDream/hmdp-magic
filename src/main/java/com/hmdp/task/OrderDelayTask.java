package com.hmdp.task;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
@Slf4j
public class OrderDelayTask {
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private KafkaTemplate<String,Object> kafkaTemplate;
    @Resource
    private RedissonClient redissonClient;  // ✅ 注入 Redisson
    
    private static final String ZSET_KEY = "order:delay:queue";
    private static final String KAFKA_CANCEL_TOPIC = "order.cancel.topic";
   // private static final String LOCK_KEY = "lock:task:order:delay";  // ✅ 分布式锁 key

    private DefaultRedisScript<List> luaScript;

    @PostConstruct
    public void init(){
        luaScript = new DefaultRedisScript<>();
        luaScript.setLocation(new ClassPathResource("order_delay.lua"));
        luaScript.setResultType(List.class);
        log.info("订单自动取消延迟队列加载完成");
    }

    @Scheduled(fixedRate = 1000)
    public void scanTimeoutOrders(){

                long now = System.currentTimeMillis();
                //执行lua脚本，原子性地获取超时订单并删除
                List<Object> timeoutOrders = stringRedisTemplate.execute(
                        luaScript,
                        Collections.singletonList(ZSET_KEY),
                        String.valueOf(now),
                        "100"
                );
                if (timeoutOrders == null || timeoutOrders.isEmpty()) {
                    return;
                }

                log.info("订单自动取消队列发现了{}个超时订单,开始投递到kafka消息队列", timeoutOrders.size());
                //投递到kafka
                for (Object orderId : timeoutOrders) {
                    try {
                        kafkaTemplate.send(KAFKA_CANCEL_TOPIC, String.valueOf(orderId));
                        log.debug("超时取消订单已投递到Kafka消息队列：orderId={}", orderId);
                    } catch (Exception e) {
                        log.error("超时取消订单已投递到Kafka消息队列失败：orderId={}", orderId);
                        //投递失败放回到ZSet队列后面可以添加更加合理的处理逻辑
                        log.info("超时取消订单重新投放到redis中");
                        stringRedisTemplate.opsForZSet().add(ZSET_KEY, orderId.toString(), now);
                    }
                }


    }

}
