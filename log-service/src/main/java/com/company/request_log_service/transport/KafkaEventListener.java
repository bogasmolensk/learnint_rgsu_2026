package com.company.request_log_service.transport;

import com.company.request_log_service.core.EventProcessor;
import com.company.request_log_service.mail.LetterSender;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.events.transport", havingValue = "kafka", matchIfMissing = true)
public class KafkaEventListener {

    private final EventProcessor processor;
    private final LetterSender sender;

    public KafkaEventListener(EventProcessor processor, LetterSender sender) {
        this.processor = processor;
        this.sender = sender;
    }

    @KafkaListener(topics = KafkaConsumerConfig.TOPIC, groupId = "log-service")
    public void onMessage(String payload) {
        EventProcessor.Result result = processor.handle(payload, "kafka");
        if (result.created()) {
            sender.send(result);
        }
    }
}