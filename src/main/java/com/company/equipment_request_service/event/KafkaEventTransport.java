package com.company.equipment_request_service.event;

import org.springframework.kafka.core.KafkaTemplate;

import java.util.concurrent.TimeUnit;

public class KafkaEventTransport implements EventTransport {

    public static final String TOPIC = "request-events";

    private final KafkaTemplate<String, String> template;

    public KafkaEventTransport(KafkaTemplate<String, String> template) {
        this.template = template;
    }

    @Override
    public String name() {
        return "kafka";
    }

    @Override
    public void publish(String key, String json) throws Exception {
        template.send(TOPIC, key, json).get(5, TimeUnit.SECONDS);
    }
}