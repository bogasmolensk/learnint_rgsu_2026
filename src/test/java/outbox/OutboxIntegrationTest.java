package com.company.equipment_request_service.outbox;

import com.company.equipment_request_service.BaseIntegrationTest;
import com.company.equipment_request_service.event.EventTransport;
import com.company.equipment_request_service.repository.RequestStatusHistoryRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OutboxIntegrationTest extends BaseIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired OutboxPublisher publisher;

    @MockBean EventTransport transport;
    @MockBean RequestStatusHistoryRepository historyRepo;

    private final String EMP = basic("emp_one", "demo-emp1");
    private final String APPR = basic("appr_one", "demo-appr1");

    @BeforeEach
    void setUp() {
        when(historyRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(transport.name()).thenReturn("mock");
    }

    private static String basic(String login, String pass) {
        return "Basic " + Base64.getEncoder().encodeToString((login + ":" + pass).getBytes());
    }

    private long create() throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/requests")
                        .header("Authorization", EMP)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"equipmentName\":\"Monitor\",\"quantity\":1,\"justification\":\"x\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private void submit(long id) throws Exception {
        mvc.perform(post("/api/v1/requests/" + id + "/submit")
                        .header("Authorization", EMP)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0}"))
                .andExpect(status().isOk());
    }

    private void approve(long id, int version) throws Exception {
        mvc.perform(post("/api/v1/requests/" + id + "/approve")
                        .header("Authorization", APPR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":" + version + "}"))
                .andExpect(status().isOk());
    }

    private Map<String, Object> approveEvent(long id) {
        return jdbc.queryForMap("""
                select * from event_outbox
                where request_id = ? and event_type = 'REQUEST_APPROVED'
                """, id);
    }

    private int approveEventCount(long id) {
        return jdbc.queryForObject("""
                select count(*) from event_outbox
                where request_id = ? and event_type = 'REQUEST_APPROVED'
                """, Integer.class, id);
    }

    private int totalEventCount(long id) {
        return jdbc.queryForObject(
                "select count(*) from event_outbox where request_id = ?", Integer.class, id);
    }

    @Test
    void approve_writesOutboxEvent_inSameTransaction() throws Exception {
        long id = create();
        submit(id);
        approve(id, 1);

        // каждый переход даёт своё событие: submit + approve
        assertThat(totalEventCount(id)).isEqualTo(2);

        Map<String, Object> row = approveEvent(id);
        assertThat(row.get("event_type")).isEqualTo("REQUEST_APPROVED");
        assertThat(row.get("status")).isEqualTo("NEW");

        // JSONB нормализует текст, поэтому проверяем значения полей, а не подстроку
        JsonNode payload = mapper.readTree(String.valueOf(row.get("payload")));
        assertThat(payload.get("schemaVersion").asInt()).isEqualTo(1);
        assertThat(payload.get("eventType").asText()).isEqualTo("REQUEST_APPROVED");
        assertThat(payload.get("requestId").asLong()).isEqualTo(id);
        assertThat(payload.get("previousStatus").asText()).isEqualTo("UNDER_REVIEW");
        assertThat(payload.get("newStatus").asText()).isEqualTo("APPROVED");
        assertThat(payload.hasNonNull("eventId")).isTrue();
        assertThat(payload.hasNonNull("occurredAt")).isTrue();
        assertThat(payload.hasNonNull("authorId")).isTrue();
    }

    @Test
    void forbiddenTransition_writesNoEvent() throws Exception {
        long id = create();   // DRAFT — одобрять нельзя

        mvc.perform(post("/api/v1/requests/" + id + "/approve")
                        .header("Authorization", APPR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0}"))
                .andExpect(status().isConflict());

        assertThat(totalEventCount(id)).isZero();
    }

    @Test
    void rollback_writesNoEvent() throws Exception {
        long id = create();
        submit(id);
        int before = totalEventCount(id);

        when(historyRepo.save(any())).thenThrow(new RuntimeException("история недоступна"));

        mvc.perform(post("/api/v1/requests/" + id + "/approve")
                        .header("Authorization", APPR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1}"))
                .andExpect(status().isInternalServerError());

        assertThat(approveEventCount(id)).isZero();
        assertThat(totalEventCount(id)).isEqualTo(before);
        assertThat(jdbc.queryForObject(
                "select status from equipment_requests where id = ?", String.class, id))
                .isEqualTo("UNDER_REVIEW");
    }

    @Test
    void publisher_marksSent_afterBrokerAck() throws Exception {
        long id = create();
        submit(id);
        approve(id, 1);

        publisher.tick();

        assertThat(approveEvent(id).get("status")).isEqualTo("SENT");
        assertThat(jdbc.queryForObject(
                "select count(*) from event_outbox where request_id = ? and status <> 'SENT'",
                Integer.class, id)).isZero();
    }

    @Test
    void brokerDown_requestStillProcessed_eventStaysNew() throws Exception {
        doThrow(new IllegalStateException("broker down"))
                .when(transport).publish(anyString(), anyString());

        long id = create();
        submit(id);
        approve(id, 1);

        publisher.tick();

        assertThat(jdbc.queryForObject(
                "select status from equipment_requests where id = ?", String.class, id))
                .isEqualTo("APPROVED");

        assertThat(approveEvent(id).get("status")).isEqualTo("NEW");
        assertThat(jdbc.queryForObject(
                "select coalesce(sum(attempts), 0) from event_outbox where request_id = ?",
                Integer.class, id)).isGreaterThanOrEqualTo(1);
    }
}