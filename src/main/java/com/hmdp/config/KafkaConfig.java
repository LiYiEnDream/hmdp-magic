package com.hmdp.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class KafkaConfig {
    
    public static final String SECKILL_ORDER_TOPIC = "seckill.order.topic";
    public static final String DEAD_LETTER_TOPIC = "seckill.order.dlt";
    // 新增：订单取消主题
    public static final String ORDER_CANCEL_TOPIC = "order.cancel.topic";
    public static final String ORDER_CANCEL_DLT = "order.cancel.dlt";
    // 秒杀订单生成主题配置
    @Bean
    public NewTopic seckillOrderTopic() {
        return new NewTopic(SECKILL_ORDER_TOPIC, 3, (short) 1);
    }
    //秒杀订单生成死信对列配置
    @Bean
    public NewTopic deadLetterTopic() {
        return new NewTopic(DEAD_LETTER_TOPIC, 1, (short) 1);
    }
    
    // 新增：订单取消主题配置
    @Bean
    public NewTopic orderCancelTopic() {
        return new NewTopic(ORDER_CANCEL_TOPIC, 2, (short) 1);
    }
    
    // 新增：订单取消死信队列
    @Bean
    public NewTopic orderCancelDeadLetterTopic() {
        return new NewTopic(ORDER_CANCEL_DLT, 1, (short) 1);
    }
    
    @Bean
    public KafkaTemplate<String, Object> kafkaTemplate(ProducerFactory<String, Object> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }
    
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, Object> kafkaListenerContainerFactory(
            ConsumerFactory<String, Object> consumerFactory,
            KafkaTemplate<String, Object> kafkaTemplate) {
        ConcurrentKafkaListenerContainerFactory<String, Object> factory = 
            new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setConcurrency(3);// 这里设置了 3 个并发消费者
        //目前所有对列用的都是同一个错误处理器
        //配置错误处理器：重试3次后发送到死信队列
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(
                new DeadLetterPublishingRecoverer(kafkaTemplate),
                new FixedBackOff(1000L, 3)
        );
        //
        factory.setCommonErrorHandler(errorHandler);

        return factory;
    }
}
