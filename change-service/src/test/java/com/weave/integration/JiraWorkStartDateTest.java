package com.weave.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.integration.service.JiraQueryService;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class JiraWorkStartDateTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private List<JsonNode> list(String json) throws Exception {
        List<JsonNode> out = new ArrayList<>();
        mapper.readTree(json).forEach(out::add);
        return out;
    }

    @Test
    void findsDateFieldNamedStartDateOnly() throws Exception {
        assertThat(JiraQueryService.findStartDateField(list("""
                [{"id":"customfield_10001","name":"Start date","schema":{"type":"string"}},
                 {"id":"duedate","name":"Due date","schema":{"type":"date"}},
                 {"id":"customfield_10015","name":"Start date","schema":{"type":"date"}}]"""))).isEqualTo("customfield_10015");
        assertThat(JiraQueryService.findStartDateField(list("""
                [{"id":"customfield_20000","name":"시작일","schema":{"type":"date"}}]"""))).isEqualTo("customfield_20000");
        assertThat(JiraQueryService.findStartDateField(list("[{\"id\":\"duedate\",\"name\":\"Due date\",\"schema\":{\"type\":\"date\"}}]"))).isNull();
        assertThat(JiraQueryService.findStartDateField(null)).isNull();
    }

    @Test
    void usesStartFieldThenCreatedDateInSeoul() throws Exception {
        JsonNode withStart = mapper.readTree("""
                {"fields":{"customfield_10015":"2026-12-03","created":"2026-11-20T09:00:00.000+0900"}}""");
        assertThat(JiraQueryService.workStartDate(withStart, "customfield_10015")).isEqualTo("2026-12-03");

        // UTC 15:30은 서울 다음 날 00:30
        JsonNode emptyStart = mapper.readTree("""
                {"fields":{"customfield_10015":null,"created":"2026-11-20T15:30:00.000+0000"}}""");
        assertThat(JiraQueryService.workStartDate(emptyStart, "customfield_10015")).isEqualTo("2026-11-21");
        assertThat(JiraQueryService.workStartDate(emptyStart, null)).isEqualTo("2026-11-21");

        assertThat(JiraQueryService.workStartDate(mapper.readTree("{\"fields\":{}}"), null)).isNull();
    }
}
