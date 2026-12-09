package com.company.request_log_service.mail;

import com.company.request_log_service.core.EventProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
public class LetterSender {

    private static final Logger log = LoggerFactory.getLogger(LetterSender.class);

    private final JavaMailSender mail;
    private final boolean enabled;
    private final String from;

    public LetterSender(JavaMailSender mail,
                        @Value("${app.mail.enabled:false}") boolean enabled,
                        @Value("${app.mail.from}") String from) {
        this.mail = mail;
        this.enabled = enabled;
        this.from = from;
    }

    // Внешний побочный эффект: вызывается ПОСЛЕ коммита. Здесь возможно окно дубликата
    public void send(EventProcessor.Result result) {
        if (!enabled) {
            return;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo("author-" + result.requestId() + "@equipment.local");
            message.setSubject("Заявка №" + result.requestId());
            message.setText(result.letter() + "\n\neventId: " + result.eventId());
            mail.send(message);
            log.info("Письмо отправлено eventId={} requestId={}", result.eventId(), result.requestId());
        } catch (Exception e) {
            log.warn("Письмо не отправлено eventId={} requestId={}: {}",
                    result.eventId(), result.requestId(), e.getMessage());
        }
    }
}