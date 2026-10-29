package com.weave.scope.service;

import com.weave.global.exception.BusinessException;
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
import java.util.UUID;

/**
 * C-05: 근거 인용 상세 조회, C-07: 근거 수동 추가, C-08: 근거 제외
 *
 * G의 프로젝트 접근 권한·감사 기록, B의 요청 항목 확인, A의 청크 확인은 Facade 연동 후 추가한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EvidenceService {

    private final ItemEvidenceRepository itemEvidenceRepository;

    // 제외된 근거도 조회한다 (판단 이력에서 당시 근거를 확인할 수 있어야 하므로)
    public EvidenceDetailResponse findDetail(UUID projectId, UUID evidenceId) {
        // TODO(G): 경로 프로젝트 접근 권한 확인
        ItemEvidence evidence = itemEvidenceRepository.findById(evidenceId)
                .orElseThrow(() -> new BusinessException(ScopeErrorCode.EVIDENCE_NOT_FOUND));
        // TODO(B): 근거의 요청 항목이 경로 프로젝트 소속인지 확인 (아니면 ScopeErrorCode.EVIDENCE_NOT_FOUND)

        // TODO(A): documentChunkId로 문서 ID·제목·유형, 문서 버전 ID·번호, 페이지, 조항, 오프셋 조회.
        //          청크를 찾지 못해도 오류로 막지 않고 null
        //          근거·제외 정보는 테스트 코드로 검증함. 연결 후 통합 테스트·Postman으로 source까지 확인
        EvidenceDetailResponse.Source source = null;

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
        // TODO(G): 경로 프로젝트 접근 권한 확인
        // TODO(B): 요청 항목 존재·경로 프로젝트 소속 확인 (아니면 404), 검토 버전 동결이면 ScopeErrorCode.REVIEW_VERSION_FROZEN, 검토 버전의 기준선 ID 조회
        // TODO(A): 청크 존재 확인 (아니면 404), 기준선 소속 아니면 ScopeErrorCode.CHUNK_NOT_IN_BASELINE,
        //          청크 본문에 quote가 없으면 ScopeErrorCode.QUOTE_NOT_IN_CHUNK (공백 차이 무시)
        // A 연동 전에는 인용문 위치를 확인하지 못하므로 false로 저장한다
        boolean locationVerified = false;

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

        // TODO(G): 감사 기록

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
        ItemEvidence evidence = itemEvidenceRepository.findById(evidenceId)
                .orElseThrow(() -> new BusinessException(ScopeErrorCode.EVIDENCE_NOT_FOUND));

        // TODO(G): 경로 프로젝트 접근 권한 확인
        // TODO(B): 근거의 요청 항목이 경로 프로젝트 소속인지 확인 (아니면 ScopeErrorCode.EVIDENCE_NOT_FOUND),
        //          검토 버전 동결이면 ScopeErrorCode.REVIEW_VERSION_FROZEN

        // 이미 제외된 근거면 ScopeErrorCode.EVIDENCE_ALREADY_EXCLUDED. 변경은 트랜잭션 종료 시 반영된다
        evidence.exclude(request.exclusionReason(), actorMemberId, OffsetDateTime.now(ZoneOffset.UTC));

        // TODO(G): 감사 기록

        return new EvidenceExclusionResponse(
                evidence.getItemEvidenceId(),
                evidence.getRequestItemId(),
                evidence.getExclusionReason(),
                evidence.getExcludedBy(),
                evidence.getExcludedAt()
        );
    }
}
