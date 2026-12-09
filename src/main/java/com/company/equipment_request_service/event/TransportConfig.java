package com.company.equipment_request_service.event;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.HashMap;
import java.util.Map;

@Configuration
public class TransportConfig {

    @Bean
    @ConditionalOnProperty(name = "app.events.transport", havingValue = "kafka", matchIfMissing = true)
    public KafkaTemplate<String, String> eventKafkaTemplate(KafkaProperties props) {
        Map<String, Object> cfg = new HashMap<>(props.buildProducerProperties(null));
        cfg.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        cfg.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        cfg.put(ProducerConfig.ACKS_CONFIG, "all");
        cfg.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        cfg.put(ProducerConfig.RETRIES_CONFIG, 3);
        cfg.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5000);
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(cfg));
    }

    // В тестах выключается, чтобы не ждать недоступный брокер
    @Bean
    @ConditionalOnProperty(name = "app.events.topic-auto-create", havingValue = "true", matchIfMissing = true)
    public NewTopic requestEventsTopic() {
        return new NewTopic(KafkaEventTransport.TOPIC, 1, (short) 1);
    }

    @Bean
    @ConditionalOnProperty(name = "app.events.transport", havingValue = "kafka", matchIfMissing = true)
    public EventTransport kafkaTransport(KafkaTemplate<String, String> template) {
        return new KafkaEventTransport(template);
    }

    @Bean
    @ConditionalOnProperty(name = "app.events.transport", havingValue = "redis")
    public EventTransport redisTransport(StringRedisTemplate redis) {
        return new RedisEventTransport(redis);
    }
}