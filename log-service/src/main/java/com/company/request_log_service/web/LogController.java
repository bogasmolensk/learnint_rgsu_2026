package com.company.request_log_service.web;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/logs")
public class LogController {

    private final JdbcTemplate jdbc;

    public LogController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) Long requestId) {
        if (requestId == null) {
            return jdbc.queryForList("select * from decision_log order by id desc limit 100");
        }
        return jdbc.queryForList("select * from decision_log where request_id = ? order by id", requestId);
    }

    @GetMapping("/processed")
    public List<Map<String, Object>> processed() {
        return jdbc.queryForList("select * from processed_event order by processed_at desc limit 100");
    }
}