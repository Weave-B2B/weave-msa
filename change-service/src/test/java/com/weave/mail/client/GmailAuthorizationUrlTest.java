package com.weave.mail.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.weave.mail.config.GmailProperties;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class GmailAuthorizationUrlTest {
    @Test
    void combinedAuthorizationRequestsReadAndComposeInOneConsent() {
        var client = new GmailApiClient(new GmailProperties(true, "client", "secret", "http://localhost/callback",
                null, null, null, null, "key", "INBOX", null));
        String query = URI.create(client.authorizationUrl("state", "person@example.com", true)).getRawQuery();
        Map<String, String> params = Arrays.stream(query.split("&"))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.toMap(pair -> URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                        pair -> URLDecoder.decode(pair.length > 1 ? pair[1] : "", StandardCharsets.UTF_8)));
        assertThat(Arrays.asList(params.get("scope").split(" ")))
                .contains(GmailApiClient.READ_SCOPE, GmailApiClient.COMPOSE_SCOPE);
        assertThat(params.get("include_granted_scopes")).isEqualTo("true");
        assertThat(params.get("access_type")).isEqualTo("offline");
    }
}
