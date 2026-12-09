package com.company.request_log_service;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class RequestLogServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RequestLogServiceApplication.class, args);
    }
}