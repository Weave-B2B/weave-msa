package com.weave.project.service;

import com.weave.global.exception.BusinessException;
import com.weave.project.dto.InternalBaselineChunksResponse;
import com.weave.project.entity.Baseline;
import com.weave.project.entity.BaselineDocument;
import com.weave.project.entity.DocumentChunk;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.BaselineDocumentRepository;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.DocumentChunkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** AI Server 내부 조회: 기준선 문서·AI 색인 청크 (서비스 토큰 인증, 회원 권한 확인 없음) */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InternalBaselineQueryService {

    private final BaselineRepository baselineRepository;
    private final BaselineDocumentRepository baselineDocumentRepository;
    private final DocumentChunkRepository documentChunkRepository;

    public InternalBaselineChunksResponse getChunks(UUID baselineId) {
        Baseline baseline = baselineRepository.findById(baselineId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.BASELINE_NOT_FOUND));
        UUID projectId = baseline.getProject().getProjectId();
        UUID currentId = baseline.isActive() ? baselineId
                : baselineRepository.findFirstByProjectProjectIdAndBaselineStatus(projectId, BaselineStatus.ACTIVE)
                        .map(Baseline::getBaselineId).orElse(null);
        List<BaselineDocument> docs = baselineDocumentRepository.findWithVersionByBaseline(baseline);
        List<DocumentChunk> chunks = docs.isEmpty() ? List.of()
                : documentChunkRepository.findByDocumentVersionInAndChunkOriginOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(
                        docs.stream().map(BaselineDocument::getDocumentVersion).toList(), DocumentChunk.ORIGIN_AI_INDEX);
        return new InternalBaselineChunksResponse(baselineId, projectId, baseline.getBaselineVersionNo(),
                baseline.getBaselineStatus().name(), baseline.getBaselineEffectiveDate(), currentId,
                docs.stream().map(InternalBaselineChunksResponse.Document::from).toList(),
                chunks.stream().map(InternalBaselineChunksResponse.Chunk::from).toList());
    }
}
