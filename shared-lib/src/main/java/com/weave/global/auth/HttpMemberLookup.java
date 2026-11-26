package com.weave.global.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.UUID;
import java.net.URI;
import org.springframework.web.util.UriComponentsBuilder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;

@Slf4j
public class HttpMemberLookup implements MemberLookup {
    private final RestClient client;
    private final IdentityProperties properties;
    private final String token;

    public HttpMemberLookup(RestClient client, IdentityProperties properties, String token) {
        this.client = client;
        this.properties = properties;
        this.token = token;
    }

    @Override
    public MemberLookupResult find(UUID userId, UUID sessionId, UUID companyId) {
        try {
            URI uri = UriComponentsBuilder.fromUriString(properties.baseUrl())
                    .path("/internal/v1/auth/members")
                    .queryParam("userId", userId).queryParam("sessionId", sessionId).queryParam("companyId", companyId)
                    .build().toUri();
            IdentityResponse response = client.get().uri(uri)
                    .header("X-Internal-Token", token)
                    .retrieve().onStatus(HttpStatusCode::isError, (req, res) -> { throw unavailable("identity returned " + res.getStatusCode()); })
                    .body(IdentityResponse.class);
            if (response == null || response.status() == null) throw unavailable("identity response is empty");
            LookupStatus status = LookupStatus.valueOf(response.status());
            if (status == LookupStatus.ACTIVE_MEMBER && (response.companyMemberId() == null || response.companyRole() == null))
                throw unavailable("active identity response is incomplete");
            return new MemberLookupResult(response.companyMemberId(), response.companyRole() == null ? null : CompanyRole.valueOf(response.companyRole()), status);
        } catch (BusinessException e) { throw e; }
        catch (Exception e) { log.warn("identity member lookup failed: {}", e.toString()); throw unavailable(e.getClass().getSimpleName()); }
    }

    private BusinessException unavailable(String reason) {
        log.warn("identity member lookup unavailable: {}", reason);
        return new BusinessException(GlobalErrorCode.SERVICE_UNAVAILABLE);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record IdentityResponse(String status, UUID companyMemberId, String companyRole) {}
}
