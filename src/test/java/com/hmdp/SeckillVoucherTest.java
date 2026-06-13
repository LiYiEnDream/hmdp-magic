package com.hmdp;

import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.utils.UserHolder;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

@Slf4j
@SpringBootTest
public class SeckillVoucherTest {
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Resource
    private IVoucherOrderService voucherOrderService;
    
    @Test
    public void testAddOrder() throws InterruptedException {
        log.info("========== 开始测试秒杀下单 ==========");
        
        try {
            // 1. 设置用户信息
            UserDTO user = new UserDTO(3L, "张三", "https://picsum.photos/200/300");
            UserHolder.saveUser(user);
            log.info("用户信息已设置: userId={}", user.getId());

            // 2. 调用秒杀方法
            log.info("开始调用 seckillVoucher(1L)");
            Result result = voucherOrderService.seckillVoucher(12L);
            
            // 3. 输出结果
            log.info("秒杀结果: {}", result);
            if (result.getData() != null) {
                log.info("订单ID: {}", result.getData());
            }
            
            // 4. ✅ 卡住线程 2 分钟，观察延迟队列和订单取消的日志
            log.info("========== 开始等待 60秒，观察延迟队列日志 ==========");
            log.info("提示：请观察控制台是否有以下日志：");
            log.info("  - 订单自动取消延迟队列加载完成");
            log.info("  - 订单自动取消队列发现了X个超时订单");
            log.info("  - 超时取消订单已投递到Kafka消息队列");
            log.info("  - [订单取消消费者]收到取消消息");
            log.info("  - 【订单自动取消】orderId=xxx");
            
            for (int i = 1; i <= 60; i++) {  // 120 秒 = 2 分钟
                Thread.sleep(1000);
                if (i % 10 == 0) {
                    log.info("已等待 {} 秒...", i);
                }
            }
            
            log.info("========== 2 分钟等待结束 ==========");
            log.info("提示：检查数据库中订单状态是否已变为 4（已取消）");
            
        } catch (Exception e) {
            log.error("测试失败", e);
            throw e;
        } finally {
            // 清理用户信息
            UserHolder.removeUser();
        }
    }
}
