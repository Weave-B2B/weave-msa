package com.weave.run.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.run.dto.RunDiagnostics;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.AnalysisRun;
import com.weave.run.entity.AnalysisRunAgent;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunResult;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.run.repository.RunCoordinationRepository;
import com.weave.run.repository.RunResultRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class RunDiagnosticsService {
    private final AnalysisRunRepository runs;
    private final RunResultRepository results;
    private final RunCoordinationRepository coordinations;
    private final RunAuthorizationGateway authorization;
    private final ObjectMapper mapper;

    public RunDiagnosticsService(
            AnalysisRunRepository runs,
            RunResultRepository results,
            RunAuthorizationGateway authorization,
            ObjectMapper mapper
    ) {
        this(runs, results, null, authorization, mapper);
    }

    @Autowired
    public RunDiagnosticsService(
            AnalysisRunRepository runs,
            RunResultRepository results,
            RunCoordinationRepository coordinations,
            RunAuthorizationGateway authorization,
            ObjectMapper mapper
    ) {
        this.runs = runs;
        this.results = results;
        this.coordinations = coordinations;
        this.authorization = authorization;
        this.mapper = mapper;
    }

    public RunDiagnostics get(UUID projectId, UUID requestId, CurrentMember actor) {
        if (actor == null || actor.companyMemberId() == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        // This role comes from the verified active-company membership, not a query/header flag.
        if (!actor.hasAnyRole(CompanyRole.OWNER, CompanyRole.ADMIN, CompanyRole.COMPANY_ADMIN)) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        }
        authorization.assertCanReadChangeRequest(actor.companyMemberId(), projectId);
        var run = runs.findByChangeRequestId(requestId);
        if (run.isEmpty()) return new RunDiagnostics(null, List.of());
        if (!projectId.equals(run.get().getProjectId())) {
            throw new BusinessException(GlobalErrorCode.NOT_FOUND);
        }
        UUID runId = run.get().getRunId();
        var failures = results.findTop20ByRunIdAndExecutionStatusOrderByCreatedAtDesc(
                runId, ResultExecutionStatus.FAILED).stream().map(this::failure).toList();
        String holdReason = extractHoldReason(runId);
        List<RunDiagnostics.Need> a3Needs = extractA3Needs(run.get());
        return new RunDiagnostics(runId, failures, holdReason, a3Needs);
    }

    private String extractHoldReason(UUID runId) {
        if (coordinations == null) return null;
        return coordinations.findByRunId(runId)
                .map(coord -> {
                    try {
                        JsonNode state = mapper.readTree(coord.getCoordinationState());
                        JsonNode hold = state == null ? null : state.path("hold_reason");
                        if (hold == null || hold.isNull() || hold.isMissingNode()) return null;
                        String text = hold.asText("");
                        return text.isBlank() ? null : text;
                    } catch (JsonProcessingException ignored) {
                        return null;
                    }
                })
                .orElse(null);
    }

    private List<RunDiagnostics.Need> extractA3Needs(AnalysisRun run) {
        AnalysisRunAgent a3 = run.getAgents().stream()
                .filter(a -> a.getAgentType() == AgentType.AGENT3)
                .findFirst()
                .orElse(null);
        if (a3 == null || a3.isStale() || a3.getCurrentResultId() == null) {
            return List.of();
        }
        return results.findByRunIdAndResultId(run.getRunId(), a3.getCurrentResultId())
                .filter(res -> res.getExecutionStatus() != ResultExecutionStatus.FAILED)
                .map(res -> {
                    try {
                        JsonNode payload = mapper.readTree(res.getResultPayload());
                        JsonNode needs = payload == null ? null : payload.path("needs");
                        if (needs == null || !needs.isArray()) return List.<RunDiagnostics.Need>of();
                        List<RunDiagnostics.Need> parsed = new ArrayList<>();
                        for (JsonNode n : needs) {
                            List<String> itemIds = new ArrayList<>();
                            JsonNode idsNode = n.path("item_ids");
                            if (idsNode.isArray()) {
                                idsNode.forEach(id -> {
                                    String val = id.asText("");
                                    if (!val.isBlank()) itemIds.add(val);
                                });
                            }
                            String target = n.path("target").isNull() || n.path("target").isMissingNode()
                                    ? null : n.path("target").asText(null);
                            String questionId = n.path("question_id").isNull() || n.path("question_id").isMissingNode()
                                    ? null : n.path("question_id").asText(null);
                            parsed.add(new RunDiagnostics.Need(
                                    n.path("kind").asText(""),
                                    n.path("topic").asText(""),
                                    n.path("source").asText(""),
                                    n.path("blocking").asBoolean(true),
                                    target,
                                    questionId,
                                    List.copyOf(itemIds)
                            ));
                        }
                        return List.copyOf(parsed);
                    } catch (JsonProcessingException ignored) {
                        return List.<RunDiagnostics.Need>of();
                    }
                })
                .orElse(List.of());
    }

    private RunDiagnostics.Failure failure(RunResult result) {
        String code = "TOOL_EXECUTION_FAILED";
        RunDiagnostics.Detail detail = null;
        try {
            var payload = mapper.readTree(result.getResultPayload());
            var error = payload == null ? mapper.createObjectNode() : payload.path("error");
            String candidate = error.path("code").asText();
            if (candidate.matches("[A-Z0-9_]{1,100}")) code = candidate;
            var diagnostic = error.path("diagnostic");
            // Older/raw debug payloads must not accidentally become a public API.
            if (diagnostic.path("schemaVersion").asInt() == 1
                    && "STRUCTURAL_ONLY".equals(diagnostic.path("messagePolicy").asText())) {
                detail = mapper.treeToValue(diagnostic, RunDiagnostics.Detail.class);
            }
        } catch (JsonProcessingException ignored) {
            // Legacy/malformed records still show timestamp, stage and safe code.
        }
        return new RunDiagnostics.Failure(result.getResultId(), result.getAgentType().name(),
                result.getResultRevision(), result.getCreatedAt(), code, detail);
    }
}
