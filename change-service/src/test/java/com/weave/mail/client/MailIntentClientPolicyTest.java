package com.weave.mail.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import com.weave.mail.service.CompanyMailPolicy.Decision;
import com.weave.mail.service.CompanyMailPolicy.Mode;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class MailIntentClientPolicyTest {
    @Test
    void sendsOnlyCurrentMessageAndResolvedPolicy() {
        var builder = RestClient.builder();
        var project = UUID.randomUUID();
        var company = UUID.randomUUID();
        var server = MockRestServiceServer.bindTo(builder).build();
        var client = new MailIntentClient("http://localhost", "test", builder);
        server.expect(requestTo("http://localhost/internal/v1/mail-intents/company-policy"))
                .andExpect(header("X-Internal-Token", "test"))
                .andExpect(content().json("""
                    {"companyId":"%s","projectId":"%s","policyMode":"ALLOW","body":"body","subject":"subject"}
                    """.formatted(company, project), org.springframework.test.json.JsonCompareMode.STRICT))
                .andRespond(withSuccess("""
                    {"intent":"CHANGE_REQUEST","confidence":0.97,"reason":"ok","reviewRequired":false,"maskingStatus":"MASKED"}
                    """, MediaType.APPLICATION_JSON));
        var intent = client.classify("subject", "body", project, new Decision(company, Mode.ALLOW, 1));
        assertThat(intent.maskingStatus()).isEqualTo("MASKED");
        server.verify();
    }
}
