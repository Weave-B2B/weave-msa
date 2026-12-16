package com.weave.run.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.run.dto.RunDiagnostics;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunResult;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.repository.AnalysisRunRepository;
import com.weave.run.repository.RunResultRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RunDiagnosticsService {
    private final AnalysisRunRepository runs;
    private final RunResultRepository results;
    private final RunAuthorizationGateway authorization;
    private final ObjectMapper mapper;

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
        return new RunDiagnostics(runId, failures);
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
