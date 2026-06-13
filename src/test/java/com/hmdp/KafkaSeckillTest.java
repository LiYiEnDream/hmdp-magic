package com.hmdp;

import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EmbeddedKafka(partitions = 1, brokerProperties = {
        "listeners=PLAINTEXT://localhost:9092",
        "auto.create.topics.enable=true"
})
public class KafkaSeckillTest {

    @Autowired
    private IVoucherOrderService voucherOrderService;

    @Autowired
    private KafkaTemplate<String, Object> kafkaTemplate;

    /**
     * 测试1: 秒杀接口是否正常返回
     */
    @Test
    public void testSeckillVoucher() throws InterruptedException {
        // 模拟用户登录（需要先设置 UserHolder）
        UserHolder.saveUser(new UserDTO(1L, "test", "test"));
        // 这里假设你有一个测试用的 token

        Long voucherId = 12L;

        // 调用秒杀接口
        Result result = voucherOrderService.seckillVoucher(voucherId);

        // 验证返回结果
        assertNotNull(result);
        System.out.println("秒杀结果: " + result);

        // 等待 Kafka 消息处理完成
        Thread.sleep(3000);
    }

    /**
     * 测试2: 直接发送 Kafka 消息测试消费者
     */
    @Test
    public void testKafkaConsumer() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);

        // 构造订单数据
        Map<String, Object> orderData = new HashMap<>();
        orderData.put("userId", 1001L);
        orderData.put("voucherId", 12L);
        orderData.put("id", 999999L);

        // 发送消息到 Kafka
        kafkaTemplate.send("seckill.order.topic", String.valueOf(1001L), orderData);

        System.out.println("消息已发送，等待消费...");

        // 等待消息被消费
        boolean completed = latch.await(5, TimeUnit.SECONDS);

        if (completed) {
            System.out.println("消息消费成功");
        } else {
            System.out.println("超时，可能消息未被消费");
        }

        Thread.sleep(2000);
    }

    /**
     * 测试3: 并发秒杀测试
     */
    @Test
    public void testConcurrentSeckill() throws InterruptedException {
        int threadCount = 10;
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch endLatch = new CountDownLatch(threadCount);

        // 启动多个线程同时秒杀
        for (int i = 0; i < threadCount; i++) {
            final long userId = 1000 + i;

            new Thread(() -> {
                try {
                    startLatch.await(); // 等待统一开始

                    Map<String, Object> orderData = new HashMap<>();
                    orderData.put("userId", userId);
                    orderData.put("voucherId", 12L);
                    orderData.put("id", System.currentTimeMillis() + userId);

                    kafkaTemplate.send("seckill.order.topic", String.valueOf(userId), orderData);
                    System.out.println("用户 " + userId + " 发送秒杀请求");

                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    endLatch.countDown();
                }
            }).start();
        }

        // 所有线程同时开始
        startLatch.countDown();

        // 等待所有线程完成
        endLatch.await(10, TimeUnit.SECONDS);

        System.out.println("并发测试完成，共 " + threadCount + " 个请求");

        // 等待 Kafka 消费完成
        Thread.sleep(5000);
    }
}
