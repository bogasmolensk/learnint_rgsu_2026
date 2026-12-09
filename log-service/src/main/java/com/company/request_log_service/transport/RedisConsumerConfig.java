package com.company.request_log_service.transport;

import com.company.request_log_service.core.EventProcessor;
import com.company.request_log_service.core.NonRetryableException;
import com.company.request_log_service.mail.LetterSender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamListener;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

@Configuration
@ConditionalOnProperty(name = "app.events.transport", havingValue = "redis")
public class RedisConsumerConfig {

    public static final String STREAM = "request-events";
    public static final String DLQ = "request-events:dlq";
    public static final String GROUP = "log-service";

    @Bean
    public StreamMessageListenerContainer<String, MapRecord<String, String, String>> streamContainer(
            RedisConnectionFactory factory, RedisStreamHandler handler) {
        StreamMessageListenerContainer.StreamMessageListenerContainerOptions<String, MapRecord<String, String, String>> options =
                StreamMessageListenerContainer.StreamMessageListenerContainerOptions
                        .builder()
                        .pollTimeout(Duration.ofSeconds(2))
                        .build();
        StreamMessageListenerContainer<String, MapRecord<String, String, String>> container =
                StreamMessageListenerContainer.create(factory, options);
        container.receive(Consumer.from(GROUP, "worker-1"),
                StreamOffset.create(STREAM, ReadOffset.lastConsumed()), handler);
        container.start();
        return container;
    }

    @Component
    @ConditionalOnProperty(name = "app.events.transport", havingValue = "redis")
    public static class RedisStreamHandler implements StreamListener<String, MapRecord<String, String, String>> {

        private static final Logger log = LoggerFactory.getLogger(RedisStreamHandler.class);

        private final StringRedisTemplate redis;
        private final EventProcessor processor;
        private final LetterSender sender;
        private final ObjectMapper mapper;
        private final int maxAttempts;
        private volatile boolean groupReady = false;

        public RedisStreamHandler(StringRedisTemplate redis, EventProcessor processor,
                                  LetterSender sender, ObjectMapper mapper,
                                  @Value("${app.events.max-attempts:3}") int maxAttempts) {
            this.redis = redis;
            this.processor = processor;
            this.sender = sender;
            this.mapper = mapper;
            this.maxAttempts = maxAttempts;
        }

        @Scheduled(fixedDelay = 5000)
        public void ensureGroup() {
            if (groupReady) {
                return;
            }
            try {
                redis.execute((RedisCallback<Object>) connection ->
                        connection.streamCommands().xGroupCreate(
                                STREAM.getBytes(StandardCharsets.UTF_8),
                                GROUP,
                                ReadOffset.from("0"),
                                true));
                groupReady = true;
                log.info("Redis stream group создана: {}", GROUP);
            } catch (Exception e) {
                if (String.valueOf(e.getMessage()).contains("BUSYGROUP")) {
                    groupReady = true;
                }
            }
        }

        @Override
        public void onMessage(MapRecord<String, String, String> message) {
            String payload = message.getValue().get("payload");
            String key = message.getValue().get("key");
            try {
                EventProcessor.Result result = processor.handle(payload, "redis");
                if (result.created()) {
                    sender.send(result);
                }
                ack(message);
            } catch (NonRetryableException e) {
                toDlq(key, payload, e.getMessage());
                ack(message);
            } catch (Exception e) {
                if (attemptOf(payload) + 1 >= maxAttempts) {
                    toDlq(key, payload, e.getMessage());
                } else {
                    republishNextAttempt(key, payload);
                }
                ack(message);
            }
        }

        private void ack(MapRecord<String, String, String> message) {
            redis.opsForStream().acknowledge(STREAM, GROUP, message.getId());
        }

        private int attemptOf(String payload) {
            try {
                return mapper.readTree(payload).path("attempt").asInt(0);
            } catch (Exception e) {
                return 0;
            }
        }

        private void republishNextAttempt(String key, String payload) {
            try {
                ObjectNode node = (ObjectNode) mapper.readTree(payload);
                node.put("attempt", node.path("attempt").asInt(0) + 1);
                redis.opsForStream().add(StreamRecords.newRecord().in(STREAM)
                        .ofObject(Map.of("key", String.valueOf(key),
                                "payload", mapper.writeValueAsString(node))));
            } catch (Exception ex) {
                log.error("Не удалось переотправить событие в Redis", ex);
            }
        }

        private void toDlq(String key, String payload, String error) {
            log.error("В DLQ key={} причина={}", key, error);
            redis.opsForStream().add(StreamRecords.newRecord().in(DLQ)
                    .ofObject(Map.of("key", String.valueOf(key),
                            "payload", String.valueOf(payload),
                            "error", String.valueOf(error))));
        }
    }
}