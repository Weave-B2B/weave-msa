package com.weave.changerequest.service;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.changerequest.dto.ChangeRequestTrashResponse;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.run.facade.OrchestrationFacade;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 변경 요청 휴지통 — 문서함 휴지통과 같은 동작.
 * 삭제(휴지통으로 이동)·복원은 요청을 등록할 수 있는 프로젝트 멤버(CREATE), 완전 삭제는 프로젝트 PM·회사 관리자(UPDATE),
 * 목록은 프로젝트 멤버(READ).
 * 휴지통 요청은 목록·상세·집계·분석에서 빠진다. 요청 번호는 다시 쓰지 않는다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChangeRequestTrashService {

    private final ChangeRequestRepository changeRequestRepository;
    private final RequestSourceRepository requestSourceRepository;
    private final ChangeIdentityGateway commonFacade;
    private final ChangeRequestAuditService audit;
    private final EntityManager entityManager;
    private final OrchestrationFacade orchestrationFacade;

    /** 휴지통으로 옮긴다. 대기·진행 중인 AI 분석은 함께 멈춘다 */
    @Transactional
    public void delete(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        requireIds(projectId, changeRequestId, actorMemberId);
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.CREATE);
        var changeRequest = changeRequestRepository.findForReviewCreation(projectId, changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        var now = now();
        boolean stopped = orchestrationFacade.stopActiveRun(changeRequestId);
        changeRequest.delete(actorMemberId, now);
        audit.record(projectId, actorMemberId, "CHANGE_REQUEST", changeRequestId, "DELETE",
                audit.basicState(changeRequest), null, stopped ? "진행 중인 AI 분석 중단" : null, now);
    }

    /** 휴지통 목록 — 최근 삭제 순 */
    public List<ChangeRequestTrashResponse> listTrash(UUID projectId, UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.READ);
        var trashed = changeRequestRepository.findTrash(projectId);
        if (trashed.isEmpty()) {
            return List.of();
        }
        var ids = trashed.stream().map(ChangeRequest::getChangeRequestId).toList();
        Map<UUID, RequestSourceRepository.ListSource> firstSources = requestSourceRepository.findListSources(ids).stream()
                .collect(Collectors.toMap(RequestSourceRepository.ListSource::getChangeRequestId, source -> source,
                        (first, ignored) -> first, LinkedHashMap::new));
        Set<UUID> locked = usedInProposal(ids);
        return trashed.stream().map(cr -> {
            var source = firstSources.get(cr.getChangeRequestId());
            return new ChangeRequestTrashResponse(cr.getChangeRequestId(), cr.getCrNumber(), cr.getChangeRequestTitle(),
                    source == null ? null : source.getTitle(), source == null ? null : source.getRequester(),
                    source == null ? null : source.getChannel(), source == null ? null : source.getReceivedAt(),
                    cr.getDeletedAt(), locked.contains(cr.getChangeRequestId()));
        }).toList();
    }

    /** 휴지통에서 복원 (프로젝트 멤버) */
    @Transactional
    public void restore(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        requireIds(projectId, changeRequestId, actorMemberId);
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.CREATE);
        var changeRequest = changeRequestRepository.findTrashedForUpdate(projectId, changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        changeRequest.restore();
        audit.record(projectId, actorMemberId, "CHANGE_REQUEST", changeRequestId, "RESTORE",
                null, audit.basicState(changeRequest), null, now());
    }

    /**
     * 완전 삭제 (프로젝트 PM·회사 관리자) — 휴지통에 있는 요청만. 원문·항목·질문·메모·검토 버전·AI 분석·판단·견적 작업 기록을 지운다.
     * 제안·합의에 쓰인 요청은 그 기록의 근거라 지우지 않는다.
     * 첨부 파일(project 소유 파일 기록)과 AI 벡터 DB는 다른 서비스 소유라 남는다.
     */
    @Transactional
    public void purge(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        requireIds(projectId, changeRequestId, actorMemberId);
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.UPDATE);
        var changeRequest = changeRequestRepository.findTrashedForUpdate(projectId, changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        if (!usedInProposal(List.of(changeRequestId)).isEmpty()) {
            throw new BusinessException(ChangeRequestErrorCode.USED_IN_PROPOSAL);
        }
        var before = audit.basicState(changeRequest);
        entityManager.flush();
        deleteRows(changeRequestId);
        entityManager.clear();
        audit.record(projectId, actorMemberId, "CHANGE_REQUEST", changeRequestId, "PURGE", before, null, null, now());
    }

    /** 자식부터 지운다. 테이블 간 FK가 없는 참조(UUID 열)도 함께 정리한다 */
    private void deleteRows(UUID id) {
        String items = "SELECT ri.request_item_id FROM request_item ri WHERE ri.review_version_id IN (SELECT review_version_id FROM review_version WHERE change_request_id = :id)"
                + " OR ri.request_source_id IN (SELECT request_source_id FROM request_source WHERE change_request_id = :id)";
        String reviews = "SELECT review_version_id FROM review_version WHERE change_request_id = :id";
        String analyses = "SELECT ai_analysis_id FROM ai_analysis WHERE review_version_id IN (" + reviews + ")";
        String runs = "SELECT run_id FROM analysis_run WHERE change_request_id = :id";
        List<String> statements = List.of(
                "DELETE FROM judgment_evidence WHERE pm_judgment_id IN (SELECT pm_judgment_id FROM pm_judgment WHERE request_item_id IN (" + items + "))"
                        + " OR item_evidence_id IN (SELECT item_evidence_id FROM item_evidence WHERE request_item_id IN (" + items + ") OR ai_analysis_id IN (" + analyses + "))",
                "DELETE FROM pm_judgment WHERE request_item_id IN (" + items + ")",
                "DELETE FROM item_evidence WHERE request_item_id IN (" + items + ") OR ai_analysis_id IN (" + analyses + ")",
                "DELETE FROM estimate_line WHERE request_item_id IN (" + items + ")",
                "DELETE FROM estimate_calculation_snapshot WHERE review_version_id IN (" + reviews + ")",
                "DELETE FROM question_answer WHERE review_version_id IN (" + reviews + ") OR request_item_id IN (" + items + ")",
                "DELETE FROM ai_analysis WHERE review_version_id IN (" + reviews + ")",
                "DELETE FROM run_result WHERE run_id IN (" + runs + ")",
                "DELETE FROM run_input WHERE run_id IN (" + runs + ")",
                "DELETE FROM run_operation WHERE run_id IN (" + runs + ")",
                "DELETE FROM run_review_resolution WHERE run_id IN (" + runs + ")",
                "DELETE FROM run_coordination WHERE run_id IN (" + runs + ")",
                "DELETE FROM analysis_run_agent WHERE run_id IN (" + runs + ")",
                "DELETE FROM analysis_run WHERE change_request_id = :id",
                "DELETE FROM request_item WHERE request_item_id IN (" + items + ")",
                "DELETE FROM request_attachment WHERE request_source_id IN (SELECT request_source_id FROM request_source WHERE change_request_id = :id)",
                "DELETE FROM request_source WHERE change_request_id = :id",
                "DELETE FROM request_note WHERE change_request_id = :id",
                "DELETE FROM change_request_favorite WHERE change_request_id = :id",
                "DELETE FROM change_request_view WHERE change_request_id = :id",
                "UPDATE change_request SET review_version_id = NULL WHERE change_request_id = :id",
                "DELETE FROM review_version WHERE change_request_id = :id",
                "DELETE FROM change_request WHERE change_request_id = :id");
        for (String sql : statements) {
            entityManager.createNativeQuery(sql).setParameter("id", id).executeUpdate();
        }
    }

    /** 제안 버전(검토 버전 기준)이나 합의 항목(요청 항목 기준)에 쓰인 요청 */
    @SuppressWarnings("unchecked")
    private Set<UUID> usedInProposal(Collection<UUID> ids) {
        List<Object> rows = entityManager.createNativeQuery("""
                SELECT rv.change_request_id FROM review_version rv
                 WHERE rv.change_request_id IN (:ids)
                   AND (EXISTS (SELECT 1 FROM proposal_version pv WHERE pv.review_version_id = rv.review_version_id)
                        OR EXISTS (SELECT 1 FROM request_item ri JOIN agreement_item ai ON ai.request_item_id = ri.request_item_id
                                    WHERE ri.review_version_id = rv.review_version_id))
                """).setParameter("ids", ids).getResultList();
        Set<UUID> result = new HashSet<>();
        for (Object row : rows) {
            result.add(row instanceof UUID uuid ? uuid : UUID.fromString(row.toString()));
        }
        return result;
    }

    private static void requireIds(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null || changeRequestId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
