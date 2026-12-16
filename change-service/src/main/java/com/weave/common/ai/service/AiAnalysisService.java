package com.weave.common.ai.service;

import com.weave.changerequest.dto.SourceAnalysisReference;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.common.ai.dto.AiAnalysisSummary;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.entity.AiAnalysis;
import com.weave.common.ai.facade.AiResultHandler;
import com.weave.common.ai.repository.AiAnalysisRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records AI work, exposes immutable input/result data, and dispatches result application to the owner module. */
@Service
@RequiredArgsConstructor
public class AiAnalysisService {
    private final AiAnalysisRepository aiAnalysisRepository;
    private final Clock clock;
    private final ObjectMapper objectMapper;
    private final List<AiResultHandler> resultHandlers;
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;

    /** Retained for E's current proposal-draft flow. */
    @Transactional
    public AiJobView requestProposalDraft(UUID reviewVersionId, UUID requestedBy, String inputHash) {
        AiAnalysis saved = aiAnalysisRepository.save(AiAnalysis.pendingProposalDraft(reviewVersionId, requestedBy, inputHash, OffsetDateTime.now(clock)));
        return new AiJobView(saved.getAiAnalysisId(), saved.getAnalysisStatus());
    }

    @Transactional
    public AiJobView request(UUID reviewVersionId, UUID requestedBy, String analysisType, JsonNode input) {
        return request(reviewVersionId, requestedBy, analysisType, input, true);
    }

    /**
     * @param dispatch false면 AI 서버로 보내지 않는다. 호출한 쪽이 AI를 직접 부르고 complete/fail로 결과를 넣는 경우
     *                 (항목 분해 동기 API)에 쓴다
     */
    @Transactional
    public AiJobView request(UUID reviewVersionId, UUID requestedBy, String analysisType, JsonNode input, boolean dispatch) {
        return request(reviewVersionId, requestedBy, analysisType, input, dispatch, null);
    }

    @Transactional
    public AiJobView request(UUID reviewVersionId, UUID requestedBy, String analysisType, JsonNode input,
            boolean dispatch, SourceAnalysisReference sourceRef) {
        if (reviewVersionId == null || requestedBy == null || analysisType == null || analysisType.isBlank() || input == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "분석 요청 정보가 올바르지 않습니다.");
        }
        JsonNode snapshotInput = input;
        if (sourceRef != null) {
            if (!input.isObject()) throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
            var captured = ((com.fasterxml.jackson.databind.node.ObjectNode) input).deepCopy();
            captured.set("source_ref", objectMapper.valueToTree(sourceRef));
            snapshotInput = captured;
        }
        String snapshot = write(snapshotInput);
        AiAnalysis saved = aiAnalysisRepository.save(AiAnalysis.queued(reviewVersionId, analysisType.trim().toUpperCase(), snapshot,
                sha256(snapshot), requestedBy, OffsetDateTime.now(clock)));
        if (dispatch) {
            // 커밋 후 AI 서버로 보낸다 (AiAnalysisDispatchListener)
            eventPublisher.publishEvent(new com.weave.common.ai.dispatch.AiAnalysisRequestedEvent(
                    saved.getAiAnalysisId(), saved.getAnalysisType(), input));
        }
        return new AiJobView(saved.getAiAnalysisId(), saved.getAnalysisStatus());
    }

    @Transactional(readOnly = true)
    public AiAnalysisView get(UUID analysisId) { return toView(require(analysisId)); }

    @Transactional(readOnly = true)
    public Map<UUID, LatestAnalysisView> latest(Collection<UUID> reviewVersionIds, String analysisType) {
        if (reviewVersionIds == null || reviewVersionIds.isEmpty()) return Map.of();
        List<AiAnalysis> analyses = aiAnalysisRepository.findAllByReviewVersionIdInAndAnalysisTypeOrderByAnalysisCreatedAtDesc(
                reviewVersionIds.stream().filter(java.util.Objects::nonNull).distinct().toList(), type(analysisType));
        Map<UUID, List<AiAnalysis>> grouped = new LinkedHashMap<>();
        analyses.forEach(a -> grouped.computeIfAbsent(a.getReviewVersionId(), ignored -> new java.util.ArrayList<>()).add(a));
        Map<UUID, LatestAnalysisView> result = new LinkedHashMap<>();
        grouped.forEach((reviewVersionId, entries) -> {
            AiAnalysis mostRecent = entries.stream().max(Comparator.comparing(AiAnalysis::getAnalysisCreatedAt)).orElseThrow();
            AiAnalysis completed = entries.stream().filter(a -> "COMPLETED".equals(a.getAnalysisStatus()))
                    .max(Comparator.comparing(AiAnalysis::getAnalysisCreatedAt)).orElse(null);
            result.put(reviewVersionId, new LatestAnalysisView(reviewVersionId, mostRecent.getAnalysisStatus(), completed == null ? null : toView(completed)));
        });
        return Map.copyOf(result);
    }

    @Transactional(readOnly = true)
    public List<AiAnalysisSummary> history(Collection<UUID> reviewVersionIds, String analysisType) {
        if (reviewVersionIds == null || reviewVersionIds.isEmpty()) return List.of();
        return aiAnalysisRepository.findAllByReviewVersionIdInAndAnalysisTypeOrderByAnalysisCreatedAtDesc(
                        reviewVersionIds.stream().filter(java.util.Objects::nonNull).distinct().toList(), type(analysisType))
                .stream().map(a -> new AiAnalysisSummary(a.getAiAnalysisId(), a.getReviewVersionId(), a.getAnalysisType(),
                        a.getAnalysisStatus(), a.getRequestedBy(), a.getAnalysisCreatedAt(), a.getCompletedAt())).toList();
    }

    /**
     * G-12: FAILED·재시도 가능 분석을 같은 행으로 QUEUED 되돌리고, 커밋 후 원본 입력으로 다시 보낸다.
     * 재시도 불가 상태는 상태 재확인에서 409로 거부한다(동시 요청으로 이미 재시도된 경우 포함).
     */
    @Transactional
    public AiJobView retry(UUID analysisId) {
        AiAnalysis analysis = require(analysisId);
        if (!"FAILED".equals(analysis.getAnalysisStatus()) || !Boolean.TRUE.equals(analysis.getRetryable())) {
            throw new BusinessException(com.weave.common.ai.exception.AiAnalysisErrorCode.AI_ANALYSIS_NOT_RETRYABLE);
        }
        JsonNode input = read(analysis.getInputSnapshot());
        analysis.requeueForRetry(OffsetDateTime.now(clock));
        eventPublisher.publishEvent(new com.weave.common.ai.dispatch.AiAnalysisRequestedEvent(
                analysis.getAiAnalysisId(), analysis.getAnalysisType(), input));
        return new AiJobView(analysis.getAiAnalysisId(), analysis.getAnalysisStatus());
    }

    /** Queue consumers call this; duplicate completed deliveries are no-ops. */
    @Transactional
    public void complete(UUID analysisId, JsonNode output) {
        AiAnalysis analysis = require(analysisId);
        if ("COMPLETED".equals(analysis.getAnalysisStatus())) return;
        if (output == null) throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "분석 결과는 필수입니다.");
        try {
            handler(analysis.getAnalysisType()).ifPresent(h -> h.onCompleted(analysis.getAiAnalysisId(), analysis.getReviewVersionId(), output));
        } catch (BusinessException e) {
            // 결과 반영 중 404는 '없는 분석'이 아니라 결과가 없는 대상을 가리킨 것 — 버리지 않고 거부(→ 실패)로 남기게 4xx로 바꾼다
            if (e.getErrorCode().getStatus().value() == 404) {
                throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "분석 결과가 찾을 수 없는 대상을 참조합니다. " + e.getMessage());
            }
            throw e;
        }
        analysis.complete(write(output), OffsetDateTime.now(clock));
    }

    @Transactional
    public void fail(UUID analysisId, String errorCode, boolean retryable) {
        AiAnalysis analysis = require(analysisId);
        if ("COMPLETED".equals(analysis.getAnalysisStatus())) return;
        handler(analysis.getAnalysisType()).ifPresent(h -> h.onFailed(analysis.getAiAnalysisId(), errorCode, retryable));
        analysis.fail(errorCode, retryable, OffsetDateTime.now(clock));
    }

    private AiAnalysis require(UUID id) {
        if (id == null) throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "aiAnalysisId는 필수입니다.");
        return aiAnalysisRepository.findById(id).orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "AI 분석을 찾을 수 없습니다."));
    }
    private Optional<AiResultHandler> handler(String analysisType) { return resultHandlers.stream().filter(h -> analysisType.equalsIgnoreCase(h.analysisType())).findFirst(); }
    private String type(String value) {
        if (value == null || value.isBlank()) throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "analysisType은 필수입니다.");
        return value.trim().toUpperCase();
    }
    private AiAnalysisView toView(AiAnalysis a) { return new AiAnalysisView(a.getAiAnalysisId(), a.getReviewVersionId(), a.getAnalysisType(),
            a.getAnalysisStatus(), read(a.getInputSnapshot()), read(a.getResult()), a.getErrorCode(), Boolean.TRUE.equals(a.getRetryable()),
            a.getRequestedBy(), a.getAnalysisCreatedAt(), a.getCompletedAt()); }
    private String write(JsonNode value) { try { return objectMapper.writeValueAsString(value); } catch (JsonProcessingException e) { throw new IllegalStateException("AI JSON을 저장할 수 없습니다.", e); } }
    private JsonNode read(String value) { try { return value == null ? null : objectMapper.readTree(value); } catch (JsonProcessingException e) { throw new IllegalStateException("저장된 AI JSON이 올바르지 않습니다.", e); } }
    private String sha256(String value) { try { byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)); StringBuilder out = new StringBuilder(64); for (byte b : hash) out.append(String.format("%02x", b)); return out.toString(); } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); } }
}
