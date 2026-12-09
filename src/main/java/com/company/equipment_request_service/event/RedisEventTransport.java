package com.company.equipment_request_service.event;

import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Map;

public class RedisEventTransport implements EventTransport {

    public static final String STREAM = "request-events";

    private final StringRedisTemplate redis;

    public RedisEventTransport(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public String name() {
        return "redis";
    }

    @Override
    public void publish(String key, String json) {
        RecordId id = redis.opsForStream().add(
                StreamRecords.newRecord()
                        .in(STREAM)
                        .ofObject(Map.of("key", key, "payload", json)));
        if (id == null) {
            throw new IllegalStateException("Redis не подтвердил запись в stream");
        }
    }
}