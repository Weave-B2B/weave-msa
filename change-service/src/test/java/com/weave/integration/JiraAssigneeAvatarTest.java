package com.weave.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.integration.service.JiraQueryService;
import org.junit.jupiter.api.Test;

class JiraAssigneeAvatarTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private String avatar(String fields) throws Exception {
        return JiraQueryService.assigneeAvatarUrl(mapper.readTree("{\"fields\":" + fields + "}"));
    }

    @Test
    void prefersLargeHttpsAvatarAndRejectsOtherSchemes() throws Exception {
        assertThat(avatar("""
                {"assignee":{"avatarUrls":{"48x48":"https://avatar.example/48.png","32x32":"https://avatar.example/32.png"}}}"""))
                .isEqualTo("https://avatar.example/48.png");
        assertThat(avatar("""
                {"assignee":{"avatarUrls":{"48x48":"http://avatar.example/48.png","32x32":"https://avatar.example/32.png"}}}"""))
                .isEqualTo("https://avatar.example/32.png");
        assertThat(avatar("{\"assignee\":{\"avatarUrls\":{\"48x48\":\"javascript:alert(1)\"}}}")).isNull();
        assertThat(avatar("{\"assignee\":null}")).isNull();
        assertThat(avatar("{}")).isNull();
    }
}
