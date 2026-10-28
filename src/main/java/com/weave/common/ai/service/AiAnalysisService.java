package com.weave.common.ai.service;

import com.weave.common.ai.repository.AiAnalysisRepository;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.entity.AiAnalysis;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * G. AI 분석 작업 관리 — 분석 요청 기록, SQS 송수신 결과 반영, 재시도.
 * 분석 결과를 업무 데이터에 반영하는 일(요청 항목·근거·공수 초안)은 B·C·D가 맡는다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AiAnalysisService {

    private final AiAnalysisRepository aiAnalysisRepository;
    private final Clock clock;

    @Transactional
    public AiJobView requestProposalDraft(UUID reviewVersionId, UUID requestedBy, String inputHash) {
        AiAnalysis saved = aiAnalysisRepository.save(AiAnalysis.pendingProposalDraft(
                reviewVersionId, requestedBy, inputHash, OffsetDateTime.now(clock)));
        return new AiJobView(saved.getAiAnalysisId(), saved.getAnalysisStatus());
    }
}
