package com.weave.project.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import com.weave.project.dto.ProjectHomeAttention;
import com.weave.project.exception.ProjectErrorCode;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Component
@ConditionalOnExpression("'${app.change.base-url:}'.length() > 0")
public class HttpProjectAttentionGateway implements ProjectAttentionGateway {
    private final InternalApiClient client;
    public HttpProjectAttentionGateway(@Value("${app.change.base-url}") String url,
            @Value("${app.internal.service-token:}") String token,
            @Value("${app.change.timeout:3s}") Duration timeout) {
        client = new InternalApiClient(url, token, timeout, ProjectErrorCode.EXTERNAL_NOT_CONNECTED);
    }

    @Override
    public List<ProjectHomeAttention.Request> read(Collection<UUID> projectIds, CurrentMember actor) {
        if (projectIds.isEmpty()) return List.of();
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes context)) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        String authorization = context.getRequest().getHeader("Authorization");
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        Map<String, String> headers = Map.of("Authorization", authorization,
                "X-Company-Id", actor.companyId().toString());
        List<UUID> ids = projectIds.stream().distinct().toList();
        Map<UUID, ProjectHomeAttention.Request> result = new LinkedHashMap<>();
        for (int from = 0; from < ids.size(); from += 100) {
            List<UUID> batch = ids.subList(from, Math.min(from + 100, ids.size()));
            String filter = batch.stream().map(UUID::toString).collect(Collectors.joining(","));
            for (int page = 0; ; page++) {
                JsonNode response = client.getWithHeaders(
                        "/api/v1/change-requests?projectIds={projects}&page={page}&size=100",
                        JsonNode.class, headers, filter, page);
                if (response == null || !response.path("items").isArray() || !response.has("hasNext")) {
                    throw unavailable();
                }
                for (JsonNode item : response.get("items")) {
                    JsonNode request = item.path("request");
                    UUID projectId = uuid(request, "projectId"), requestId = uuid(request, "changeRequestId");
                    if (!batch.contains(projectId)) throw unavailable();
                    String status = request.path("progressStatus").asText();
                    if (Set.of("CLOSED", "CANCELLED").contains(status)) continue;
                    boolean reanalysis = request.path("needsReanalysis").asBoolean(false);
                    JsonNode pm = request.path("scopeSummary").path("pm");
                    boolean needsReview = reanalysis || Set.of("RECEIVED", "IN_REVIEW", "REVIEWING").contains(status)
                            || pm.path("unjudged").asInt(0) > 0 || pm.path("unclear").asInt(0) > 0;
                    if (needsReview || reanalysis) result.put(requestId, new ProjectHomeAttention.Request(
                            projectId, requestId, request.path("title").asText(request.path("crNumber").asText()),
                            actor.companyMemberId().toString().equals(request.path("assigneeMemberId").asText()),
                            needsReview, reanalysis));
                }
                if (!response.path("hasNext").asBoolean()) break;
                if (response.get("items").isEmpty() || page >= 999) throw unavailable();
            }
        }
        return List.copyOf(result.values());
    }
    private UUID uuid(JsonNode value, String name) {
        try { return UUID.fromString(value.path(name).asText()); }
        catch (IllegalArgumentException exception) { throw unavailable(); }
    }
    private BusinessException unavailable() { return new BusinessException(ProjectErrorCode.EXTERNAL_NOT_CONNECTED); }
}
