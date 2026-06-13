package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.hmdp.config.KafkaConfig;
import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IVoucherOrderService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.framework.AopContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;


@Slf4j
@Service
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder> implements IVoucherOrderService {

    @Resource
    private ISeckillVoucherService seckillVoucherService;
    @Resource
    private RedisIdWorker redisIdWorker;
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private KafkaTemplate<String, Object> kafkaTemplate;
    
    @Resource
    @org.springframework.context.annotation.Lazy
    private IVoucherOrderService proxy;

    private static final DefaultRedisScript<Long> SECKILL_SCRIPT;

    static{
        SECKILL_SCRIPT = new DefaultRedisScript<>();
        SECKILL_SCRIPT.setLocation(new ClassPathResource("seckill.lua"));
        SECKILL_SCRIPT.setResultType(Long.class);
    }
    
    @Override
    public Result seckillVoucher(Long voucherId) {
        Long userId = UserHolder.getUser().getId();
        long orderId = redisIdWorker.nextId("order");

        Long result = stringRedisTemplate.execute(
                SECKILL_SCRIPT,
                Collections.emptyList(),
                voucherId.toString(), userId.toString(), String.valueOf(orderId)
        );

        int r = result.intValue();
        if(r != 0){
            return Result.fail(r == 1 ? "库存不足" : "不能重复下单");
        }

        Map<String, Object> orderData = new HashMap<>();
        orderData.put("userId", userId);
        orderData.put("voucherId", voucherId);
        orderData.put("id", orderId);
        
        kafkaTemplate.send(KafkaConfig.SECKILL_ORDER_TOPIC, String.valueOf(userId), orderData);
        
        log.info("秒杀订单消息已发送到Kafka: orderId={}", orderId);

        // ✅ 写入 Redis ZSet（延迟队列）
        String orderDelayKey = "order:delay:queue";
        double score = System.currentTimeMillis() + 30*60 * 1000;  // 20秒后
        stringRedisTemplate.opsForZSet().add(orderDelayKey, String.valueOf(orderId), score);
        
        log.info("【延迟队列】订单已加入: orderId={}, 超时时间戳={}", orderId, score);

        return Result.ok(orderId);
    }

    @KafkaListener(topics = KafkaConfig.SECKILL_ORDER_TOPIC, groupId = "seckill-order-group")
    public void handleKafkaOrder(Map<String, Object> orderData) {
        log.info("收到Kafka订单消息: {}", orderData);
        
        VoucherOrder voucherOrder = BeanUtil.mapToBean(orderData, VoucherOrder.class, true);
        
        proxy.createVoucherOrder(voucherOrder);
        
        log.info("订单创建成功: orderId={}", voucherOrder.getId());
        // 不需要手动 ACK，Spring 会在方法正常结束后自动 ACK
        // 如果抛异常，ErrorHandler 会自动重试
    }

    @Transactional
    public  void createVoucherOrder(VoucherOrder voucherOrder) {
            Long userId = voucherOrder.getUserId();

            Long count = query().eq("user_id", userId).eq("voucher_id", voucherOrder.getVoucherId()).count();
            if (count > 0) {
                log.warn("用户已经购买过一次");
                throw new RuntimeException("用户已经购买过一次");

            }
            
            boolean success = seckillVoucherService.update()
                    .setSql("stock = stock - 1")
                    .eq("voucher_id", voucherOrder.getVoucherId())
                    .gt("stock", 0)
                    .update();
                    
            if (!success) {
               log.error("数据库中库存不足，下单失败");
               throw new RuntimeException("数据库中库存不足");
            }
            //创建订单
            boolean createResult = save(voucherOrder);
            if (!createResult) {
                log.error("数据库中创建订单失败");
                throw new RuntimeException("数据库中创建订单失败");
            }


    }
}
