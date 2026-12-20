package com.weave.changerequest.dto;

import com.weave.estimate.dto.EstimateBrief;
import com.weave.scope.dto.AiScopeLabel;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.dto.ScopeSummary;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record ChangeRequestListResponse(
        List<ItemResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext
) {

    public record ItemResponse(
            UUID changeRequestId,
            UUID projectId,
            UUID assigneeMemberId,
            String crNumber,
            String title,
            // 첫 메일의 Agent 1 제목(공백 포함 20자, #115). 분석 전이거나 미지원이면 null
            String aiTitle,
            String priority,
            String progressStatus,
            Boolean needsReanalysis,
            OffsetDateTime createdAt,
            UUID reviewVersionId,
            ScopeSummary scopeSummary,
            // 첫 원문 출처(#124). 원문이 없으면 모두 null
            String requester,
            String channel,
            OffsetDateTime receivedAt,
            // 첫 원문의 Agent 1 요약. 분석 전이면 null
            String summary,
            // 원문 출처 목록(수집 순, 최대 3건). 수신함 카드 하단 행
            List<SourceResponse> sources,
            // 현재 검토 버전의 요청 항목(항목 순서)과 최근 담당자 판단·AI 라벨·AI 화면 항목 번호. 수신함 카드 R1~ 행
            List<RequestItemResponse> items,
            // AI 분석 실행 상태 (QUEUED·RUNNING이면 진행 중, HELD는 진행 상태지만 AI가 보류하고 담당자 판단·확인 대기). 실행이 없으면 null
            String analysisRunStatus,
            // 로그인 사용자의 즐겨찾기 여부
            boolean favorite,
            // 수집 메일 의도 분류 결과 (#85). 분류하지 않은 요청(수동 등록 등)은 null
            IntakeResponse intake,
            // 로그인 사용자에게 신규(구성원이 된 뒤 등록, 아직 열지 않음)
            boolean isNew,
            // 현재 검토 버전의 산정 요약. 산정 전이면 null, 원가는 프로젝트 PM·회사 관리자에게만
            EstimateBrief estimate,
            // 요청 종류 (#147): CHANGE(변경요청) · INQUIRY(문의·일정). 판정 규칙은 RequestKindSql
            String requestKind
    ) {
        public ItemResponse withEstimate(EstimateBrief value) {
            return new ItemResponse(changeRequestId, projectId, assigneeMemberId, crNumber, title, aiTitle, priority,
                    progressStatus, needsReanalysis, createdAt, reviewVersionId, scopeSummary, requester, channel,
                    receivedAt, summary, sources, items, analysisRunStatus, favorite, intake, isNew, value, requestKind);
        }
    }

    /**
     * @param intent         CHANGE_REQUEST · INQUIRY · SCHEDULE · ACKNOWLEDGEMENT · OTHER. 분류 실패면 null
     * @param reviewRequired 사람이 변경요청 여부를 판단해야 함
     */
    public record IntakeResponse(String intent, Double confidence, String reason, boolean reviewRequired,
                                 String maskingStatus) {
    }

    /** displayNo: AI 화면과 같은 항목 번호(R1~). 실행 결과가 없거나 짝이 없으면 null */
    public record RequestItemResponse(UUID requestItemId, String content, ScopeStatus pmStatus, AiScopeLabel aiLabel,
                                      String displayNo) {
    }

    public record SourceResponse(String channel, OffsetDateTime receivedAt) {
    }
}
