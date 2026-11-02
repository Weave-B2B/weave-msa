package com.weave.scope.service;

import com.weave.changerequest.dto.RequestItemContext;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.dto.ChunkView;
import com.weave.project.facade.ProjectFacade;
import com.weave.scope.dto.CreateEvidenceRequest;
import com.weave.scope.dto.EvidenceDetailResponse;
import com.weave.scope.dto.EvidenceExclusionResponse;
import com.weave.scope.dto.EvidenceResponse;
import com.weave.scope.dto.ExcludeEvidenceRequest;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.exception.ScopeErrorCode;
import com.weave.scope.repository.ItemEvidenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * C-05: 근거 인용 상세 조회, C-07: 근거 수동 추가, C-08: 근거 제외
 *
 * 모두 G 권한·B 요청 항목을 확인한다. C-07은 A 청크도 확인하고, C-07·C-08은 저장과 G 감사 기록을 한 트랜잭션으로 한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EvidenceService {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private final ItemEvidenceRepository itemEvidenceRepository;
    private final ScopeAccessChecker scopeAccessChecker;
    private final ProjectFacade projectFacade;
    private final ScopeAuditRecorder scopeAuditRecorder;

    // 제외된 근거도 조회한다 (판단 이력에서 당시 근거를 확인할 수 있어야 하므로)
    public EvidenceDetailResponse findDetail(UUID projectId, UUID evidenceId, UUID actorMemberId) {
        scopeAccessChecker.requireProjectAccess(actorMemberId, projectId);
        ItemEvidence evidence = findEvidence(evidenceId);
        // 조회라서 동결된 검토 버전의 근거도 볼 수 있다
        scopeAccessChecker.requireItemOfEvidence(projectId, evidence.getRequestItemId());

        // 청크를 찾지 못해도 근거는 보여 준다 (인용 위치만 null)
        EvidenceDetailResponse.Source source = toSource(
                projectFacade.getChunks(List.of(evidence.getDocumentChunkId())).get(evidence.getDocumentChunkId()));

        return new EvidenceDetailResponse(
                evidence.getItemEvidenceId(),
                evidence.getRequestItemId(),
                evidence.getQuote(),
                evidence.getEvidenceOrigin(),
                evidence.getAiAnalysisId(),
                evidence.getConflictType(),
                evidence.getLocationVerified(),
                evidence.getCreatedBy(),
                evidence.getCreatedAt(),
                evidence.getExcludedAt() != null,
                evidence.getExcludedAt(),
                evidence.getExcludedBy(),
                evidence.getExclusionReason(),
                source
        );
    }

    @Transactional
    public EvidenceResponse create(
            UUID projectId,
            UUID requestItemId,
            UUID actorMemberId,
            CreateEvidenceRequest request
    ) {
        RequestItemContext item = scopeAccessChecker.requireEditableItem(actorMemberId, projectId, requestItemId);
        verifyQuoteInBaselineChunk(request.documentChunkId(), request.quote(), item.baselineId());
        // 위 확인을 통과했으므로 인용문 위치가 확인된 근거다
        boolean locationVerified = true;

        // DB UNIQUE는 ai_analysis_id가 NULL인 수동 근거의 중복을 막지 못해 코드에서 확인한다
        if (itemEvidenceRepository.existsByRequestItemIdAndDocumentChunkIdAndExcludedAtIsNull(
                requestItemId, request.documentChunkId())) {
            throw new BusinessException(ScopeErrorCode.EVIDENCE_DUPLICATE);
        }

        ItemEvidence evidence = itemEvidenceRepository.save(ItemEvidence.createManual(
                requestItemId,
                request.documentChunkId(),
                request.quote(),
                request.conflictType(),
                locationVerified,
                actorMemberId,
                OffsetDateTime.now(ZoneOffset.UTC)
        ));

        scopeAuditRecorder.recordEvidenceCreated(projectId, actorMemberId, evidence);

        return new EvidenceResponse(
                evidence.getItemEvidenceId(),
                evidence.getRequestItemId(),
                evidence.getDocumentChunkId(),
                evidence.getQuote(),
                evidence.getEvidenceOrigin(),
                evidence.getConflictType(),
                evidence.getLocationVerified(),
                evidence.getCreatedBy(),
                evidence.getCreatedAt()
        );
    }

    @Transactional
    public EvidenceExclusionResponse exclude(
            UUID projectId,
            UUID evidenceId,
            UUID actorMemberId,
            ExcludeEvidenceRequest request
    ) {
        scopeAccessChecker.requireProjectAccess(actorMemberId, projectId);
        ItemEvidence evidence = findEvidence(evidenceId);
        scopeAccessChecker.requireEditableItemOfEvidence(projectId, evidence.getRequestItemId());

        // 이미 제외된 근거면 ScopeErrorCode.EVIDENCE_ALREADY_EXCLUDED. 변경은 트랜잭션 종료 시 반영된다
        evidence.exclude(request.exclusionReason(), actorMemberId, OffsetDateTime.now(ZoneOffset.UTC));

        scopeAuditRecorder.recordEvidenceExcluded(projectId, actorMemberId, evidence);

        return new EvidenceExclusionResponse(
                evidence.getItemEvidenceId(),
                evidence.getRequestItemId(),
                evidence.getExclusionReason(),
                evidence.getExcludedBy(),
                evidence.getExcludedAt()
        );
    }

    private ItemEvidence findEvidence(UUID evidenceId) {
        return itemEvidenceRepository.findById(evidenceId)
                .orElseThrow(() -> new BusinessException(ScopeErrorCode.EVIDENCE_NOT_FOUND));
    }

    private EvidenceDetailResponse.Source toSource(ChunkView chunk) {
        if (chunk == null) {
            return null;
        }
        return new EvidenceDetailResponse.Source(
                chunk.documentChunkId(),
                chunk.documentId(),
                chunk.documentTitle(),
                chunk.documentType(),
                chunk.documentVersionId(),
                chunk.documentVersionNo(),
                chunk.pageNumber(),
                chunk.paragraphRef(),
                chunk.startOffset(),
                chunk.endOffset()
        );
    }

    // 청크 존재(404) → 검토 버전의 기준선에 포함된 문서인지(400) → 청크 본문에 인용문이 있는지(400)
    private void verifyQuoteInBaselineChunk(UUID documentChunkId, String quote, UUID baselineId) {
        ChunkView chunk = projectFacade.getChunks(List.of(documentChunkId)).get(documentChunkId);
        if (chunk == null) {
            throw new BusinessException(GlobalErrorCode.NOT_FOUND, "문서 청크를 찾을 수 없습니다.");
        }
        if (!chunk.baselineIds().contains(baselineId)) {
            throw new BusinessException(ScopeErrorCode.CHUNK_NOT_IN_BASELINE);
        }
        if (!removeWhitespace(chunk.chunkText()).contains(removeWhitespace(quote))) {
            throw new BusinessException(ScopeErrorCode.QUOTE_NOT_IN_CHUNK);
        }
    }

    // 문서 추출 때 줄바꿈·띄어쓰기가 원문과 달라질 수 있어 공백을 모두 빼고 비교한다
    private static String removeWhitespace(String text) {
        return text == null ? "" : WHITESPACE.matcher(text).replaceAll("");
    }
}
