package com.company.equipment_request_service.event;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class TransportSelectionTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    KafkaAutoConfiguration.class, RedisAutoConfiguration.class))
            .withUserConfiguration(TransportConfig.class)
            .withPropertyValues(
                    "spring.kafka.bootstrap-servers=localhost:9092",
                    "app.events.topic-auto-create=false");

    @Test
    void kafkaIsDefault() {
        runner.run(ctx -> assertThat(ctx.getBean(EventTransport.class).name()).isEqualTo("kafka"));
    }

    @Test
    void redisSelectedByProperty() {
        runner.withPropertyValues("app.events.transport=redis")
                .run(ctx -> assertThat(ctx.getBean(EventTransport.class).name()).isEqualTo("redis"));
    }

    @Test
    void exactlyOneTransportBean() {
        runner.run(ctx -> assertThat(ctx.getBeansOfType(EventTransport.class)).hasSize(1));
    }
}