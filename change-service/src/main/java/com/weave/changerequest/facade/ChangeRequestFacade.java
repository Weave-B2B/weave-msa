package com.weave.changerequest.facade;

import com.weave.changerequest.dto.SourceAnalysisReference;

import com.weave.changerequest.dto.ChangeRequestCount;
import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.dto.DraftReviewContext;
import com.weave.changerequest.dto.RequestItemContext;
import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.dto.ReviewQuestionView;
import com.weave.changerequest.dto.ReviewVersionView;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.entity.ReviewVersion;
import com.weave.changerequest.service.RequestItemService;
import com.weave.changerequest.service.ReviewQueryService;
import com.weave.changerequest.service.ReviewVersionFreezeService;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.QuestionAnswerRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.changerequest.repository.ReviewVersionRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 다른 파트에 공개하는 B파트 조회·검증 진입점.
 *
 * 사용자 권한과 URL 프로젝트 소속 비교는 호출하는 파트에서 수행한다.
 * 동결 여부 조회만으로 수정 작업의 동시성까지 보장하지는 않는다.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChangeRequestFacade {

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    private static final List<String> CLOSED_STATUSES = com.weave.changerequest.entity.ProgressStatuses.CLOSED_STATUSES;

    private final ReviewVersionRepository reviewVersionRepository;
    private final RequestItemRepository requestItemRepository;
    private final ChangeRequestRepository changeRequestRepository;
    private final QuestionAnswerRepository questionAnswerRepository;
    private final RequestSourceRepository requestSourceRepository;
    // 동결 기능은 호출 시 조회하여 A·B·G 생성자 순환 참조를 끊는다.
    private final ObjectProvider<ReviewVersionFreezeService> reviewVersionFreezeServiceProvider;
    // 항목 저장 서비스도 같은 이유로 호출 시 조회한다.
    private final ObjectProvider<RequestItemService> requestItemServiceProvider;
    private final ObjectProvider<ReviewQueryService> reviewQueryServiceProvider;
    private final ObjectProvider<com.weave.changerequest.service.ChangeRequestQueryService> changeRequestQueryServiceProvider;
    private final ObjectProvider<com.weave.changerequest.service.ReviewVersionService> reviewVersionServiceProvider;

    public com.weave.changerequest.dto.ChangeRequestDetailResponse getDetailForMember(UUID projectId, UUID requestId, UUID actorId) {
        return changeRequestQueryServiceProvider.getObject().getDetail(projectId, requestId, actorId);
    }

    public void assertActiveInProject(UUID projectId, UUID changeRequestId) {
        requireId(projectId);
        requireId(changeRequestId);
        changeRequestRepository.findActiveById(changeRequestId)
                .filter(cr -> projectId.equals(cr.getProjectId()))
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
    }

    /** Serialize creation of the single analysis run for an active change request. */
    /**
     * 고객 회신 메일을 보낸 요청을 완료(CLOSED)로 바꾼다. 제외(DISMISSED)와 달리 목록에 남는다.
     * 이미 끝난 상태(완료·취소·제외)는 그대로 둔다. 고객이 다시 회신하면 메일 수집이 다시 연다.
     */
    @Transactional
    public void closeAfterReply(UUID changeRequestId) {
        changeRequestRepository.findById(changeRequestId)
                .filter(cr -> !CLOSED_STATUSES.contains(cr.getProgressStatus()))
                .ifPresent(cr -> cr.changeProgressStatus(com.weave.changerequest.entity.ProgressStatuses.CLOSED));
    }

    @Transactional
    public void lockForRunCreation(UUID projectId, UUID changeRequestId) {
        requireId(projectId);
        requireId(changeRequestId);
        changeRequestRepository.findForReviewCreation(projectId, changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
    }

    public String findLatestMailThreadId(UUID changeRequestId) {
        requireId(changeRequestId);
        return requestSourceRepository.findAllByChangeRequestId(changeRequestId).stream()
                .filter(s -> StringUtils.hasText(s.getExternalThreadId()))
                .max(Comparator.comparing(RequestSource::getReceivedAt))
                .map(RequestSource::getExternalThreadId)
                .orElse(null);
    }

    public Map<UUID, ChangeRequestCount> countChangeRequests(
            Collection<UUID> projectIds
    ) {
        if (projectIds == null || projectIds.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        if (projectIds.isEmpty()) {
            return Map.of();
        }

        var ids = new HashSet<>(projectIds);
        var changes = new java.util.HashMap<UUID, Long>();
        for (Object[] row : changeRequestRepository.countOpenChangesByProjects(ids, CLOSED_STATUSES)) {
            changes.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        var counts = new LinkedHashMap<UUID, ChangeRequestCount>();
        changeRequestRepository.countByProjects(ids, CLOSED_STATUSES).forEach(row -> counts.put(
                row.getProjectId(),
                new ChangeRequestCount(row.getOpenCount(), row.getTotalCount(),
                        changes.getOrDefault(row.getProjectId(), 0L))
        ));
        return Map.copyOf(counts);
    }

    public long countReanalysisTargets(UUID baselineId) {
        requireId(baselineId);
        return changeRequestRepository.countCurrentBaselineTargets(
                baselineId, CLOSED_STATUSES
        );
    }

    /**
     * 내부 승인 요청 시 호출. 호출 측에서 권한·판단·산정 완료를 검증한다.
     * 승인 요청 저장과 같은 트랜잭션으로 묶어 실패 시 동결도 취소한다.
     */
    @Transactional
    public ReviewContext freezeReviewVersion(
            UUID projectId,
            UUID changeRequestId,
            UUID reviewVersionId
    ) {
        return reviewVersionFreezeServiceProvider.getObject().freeze(projectId, changeRequestId, reviewVersionId);
    }

    /** D가 확인한 항목 개정 번호와 일치할 때만 동결한다. */
    @Transactional
    public ReviewContext freezeReviewVersion(
            UUID projectId, UUID changeRequestId, UUID reviewVersionId, long expectedItemRevision
    ) {
        return reviewVersionFreezeServiceProvider.getObject().freeze(
                projectId, changeRequestId, reviewVersionId, expectedItemRevision
        );
    }

    /** 기존 호출 호환: 항목·질문 개정 번호 검사. 권한·감사 기록은 호출 측에서 처리한다. */
    @Transactional
    public ReviewContext freezeReviewVersion(
            UUID projectId, UUID changeRequestId, UUID reviewVersionId,
            long expectedItemRevision, long expectedQuestionRevision
    ) {
        return reviewVersionFreezeServiceProvider.getObject().freeze(
                projectId, changeRequestId, reviewVersionId,
                expectedItemRevision, expectedQuestionRevision
        );
    }

    /** 신규 D 연결은 요청자까지 전달해 G 권한 검사·감사 기록을 함께 처리한다. */
    @Transactional
    public ReviewContext freezeReviewVersion(
            UUID projectId, UUID changeRequestId, UUID reviewVersionId,
            long expectedItemRevision, long expectedQuestionRevision, UUID actorMemberId
    ) {
        return reviewVersionFreezeServiceProvider.getObject().freeze(projectId, changeRequestId, reviewVersionId,
                expectedItemRevision, expectedQuestionRevision, actorMemberId);
    }

    public ReviewContext getReviewContext(UUID reviewVersionId) {
        var review = requireReview(reviewVersionId);

        return new ReviewContext(
                review.getReviewVersionId(),
                review.getProjectId(),
                review.getBaselineId(),
                review.getFrozenAt(),
                review.getChangeRequest().getChangeRequestId(),
                review.getReviewVersionNo(),
                review.getFrozenAt() != null
                        && !reviewVersionRepository.existsNewerFrozenVersion(
                                review.getChangeRequest().getChangeRequestId(),
                                review.getReviewVersionNo()
                        )
        );
    }

    public RequestItemContext getRequestItemContext(UUID requestItemId) {
        requireId(requestItemId);

        var item = requestItemRepository.findForContext(requestItemId)
                .orElseThrow(() -> new BusinessException(
                        GlobalErrorCode.NOT_FOUND,
                        "요청 항목을 찾을 수 없습니다."
                ));

        var review = item.getReviewVersion();
        validateReviewProject(review);

        return new RequestItemContext(
                item.getRequestItemId(),
                review.getChangeRequest().getChangeRequestId(),
                review.getProjectId(),
                review.getReviewVersionId(),
                review.getBaselineId(),
                review.getFrozenAt(),
                item.getStableItemKey(),
                item.getRetiredAt()
        );
    }

    /**
     * 변경 요청에 검토 버전이 없으면 v1을 만든다. 이미 있으면 그대로 둔다.
     * '요청 분석 및 근거'를 거치지 않고 AI 작업 화면에서 바로 오케스트레이션을 시작해도
     * 최종 승인·항목 판단이 검토 버전에 연결되도록 한다. 생성 규칙(권한·기준선·감사 기록)은 기존 검토 버전 생성과 같다.
     * 바깥 트랜잭션 없이 실행해, 동시에 생성된 경우의 충돌 예외가 호출한 쪽 트랜잭션을 되돌리지 않게 한다.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public void ensureCurrentReviewVersion(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        requireId(changeRequestId);
        var changeRequest = changeRequestRepository.findActiveById(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "변경 요청을 찾을 수 없습니다."));
        if (changeRequest.getReviewVersion() != null) {
            return;
        }
        try {
            reviewVersionServiceProvider.getObject().create(projectId, changeRequestId, actorMemberId,
                    new com.weave.changerequest.dto.CreateReviewVersionRequest(null));
        } catch (BusinessException e) {
            // 동시에 다른 요청이 v1을 먼저 만들었으면 그 버전을 쓴다
            if (e.getErrorCode() != com.weave.changerequest.exception.ChangeRequestErrorCode.REVIEW_VERSION_OUTDATED) {
                throw e;
            }
        }
    }

    public boolean isDeleted(UUID changeRequestId) {
        return changeRequestRepository.findById(changeRequestId).map(com.weave.changerequest.entity.ChangeRequest::isDeleted).orElse(false);
    }

    public CurrentReviewItems getCurrentReviewItems(UUID changeRequestId) {
        requireId(changeRequestId);

        var changeRequest = changeRequestRepository.findActiveById(changeRequestId)
                .orElseThrow(() -> new BusinessException(
                        GlobalErrorCode.NOT_FOUND,
                        "변경 요청을 찾을 수 없습니다."
                ));

        var review = changeRequest.getReviewVersion();

        if (review == null) {
            return new CurrentReviewItems(
                    changeRequest.getChangeRequestId(),
                    changeRequest.getProjectId(),
                    null,
                    List.of()
            );
        }

        validateReviewProject(review);

        if (!changeRequest.getChangeRequestId().equals(
                review.getChangeRequest().getChangeRequestId()
        )) {
            throw new BusinessException(
                    GlobalErrorCode.CONFLICT,
                    "현재 검토 버전의 소속 정보가 올바르지 않습니다."
            );
        }

        return new CurrentReviewItems(
                changeRequest.getChangeRequestId(),
                changeRequest.getProjectId(),
                review.getReviewVersionId(),
                List.copyOf(requestItemRepository.findIdsForReview(
                        review.getReviewVersionId()
                ))
        );
    }

    /** 재분석이 필요한 요청이나 이전 검토 버전의 산정을 현재 결과로 사용하지 않는다. */
    public boolean isCurrentEstimateReview(UUID changeRequestId, UUID reviewVersionId) {
        requireId(changeRequestId);
        requireId(reviewVersionId);
        var request = changeRequestRepository.findActiveById(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "변경 요청을 찾을 수 없습니다."));
        return !Boolean.TRUE.equals(request.getNeedsReanalysis())
                && !"NEEDS_REANALYSIS".equals(request.getProgressStatus())
                && request.getReviewVersion() != null
                && reviewVersionId.equals(request.getReviewVersion().getReviewVersionId());
    }

    /** 완료 결과 대조 중 항목·답변 수정과 같은 CR→검토 버전 순서로 잠근다. */
    @Transactional
    public ReviewDetailResponse lockCurrentReviewForAnalysis(UUID reviewVersionId) {
        var context = getReviewContext(reviewVersionId);
        var request = changeRequestRepository.findForReviewCreation(context.projectId(), context.changeRequestId())
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        entityManager.refresh(request, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        var review = requireReview(reviewVersionId);
        entityManager.refresh(review, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (request.getReviewVersion() == null || !reviewVersionId.equals(request.getReviewVersion().getReviewVersionId())
                || review.getFrozenAt() != null) return null;
        return getReviewDetail(context.projectId(), context.changeRequestId(), reviewVersionId);
    }

    /** 호출자는 분석 원본과 현재 입력이 같음을 먼저 검증해야 한다. */
    @Transactional
    public boolean completeReanalysis(UUID reviewVersionId, long itemRevision, long questionRevision, UUID latestSourceId) {
        var locked = lockCurrentReviewForAnalysis(reviewVersionId);
        if (locked == null || locked.itemRevision() != itemRevision || locked.questionRevision() != questionRevision
                || !Objects.equals(latestSourceId, getLatestSourceContext(locked.changeRequestId()).requestSourceId())) return false;
        var request = changeRequestRepository.findActiveById(locked.changeRequestId()).orElseThrow();
        request.clearNeedsReanalysis();
        return true;
    }

    /** 오케스트레이션 최종 검토 승인 완료 시 재분석 필요 플래그를 해제한다. */
    @Transactional
    public void clearNeedsReanalysis(UUID changeRequestId) {
        changeRequestRepository.findActiveById(changeRequestId)
                .ifPresent(req -> req.clearNeedsReanalysis());
    }

    /** 현재 유효 항목만 반환한다. */
    public ReviewItemsResponse getReviewItems(UUID reviewVersionId) {
        return buildReviewItems(reviewVersionId, false);
    }

    /** 제외된 과거 항목까지 포함한다. 이력 확인용이며 현재 집계에 사용하지 않는다. */
    public ReviewItemsResponse getReviewItemHistory(UUID reviewVersionId) {
        return buildReviewItems(reviewVersionId, true);
    }

    private ReviewItemsResponse buildReviewItems(UUID reviewVersionId, boolean includeRetired) {
        var review = requireReview(reviewVersionId);
        UUID changeRequestId =
                review.getChangeRequest().getChangeRequestId();

        var sources =
                new LinkedHashMap<UUID, ReviewItemsResponse.Source>();

        var rows = includeRetired
                ? requestItemRepository.findHistoryForReview(reviewVersionId)
                : requestItemRepository.findAllForReview(reviewVersionId);
        var items = rows.stream()
                .map(item -> {
                    var source = item.getRequestSource();

                    if (source != null) {
                        if (!changeRequestId.equals(
                                source.getChangeRequest().getChangeRequestId()
                        )) {
                            throw new BusinessException(
                                    GlobalErrorCode.CONFLICT,
                                    "항목의 원문이 다른 변경 요청에 연결되어 있습니다."
                            );
                        }

                        sources.putIfAbsent(
                                source.getRequestSourceId(),
                                new ReviewItemsResponse.Source(
                                        source.getRequestSourceId(),
                                        source.getRequestOriginalText()
                                )
                        );
                    }

                    return new ReviewItemsResponse.Item(
                            item.getRequestItemId(),
                            item.getStableItemKey(),
                            item.getContent(),
                            item.getItemType(),
                            source == null
                                    ? null
                                    : source.getRequestSourceId(),
                            item.getSourceStart(),
                            item.getSourceEnd(),
                            item.getItemOrigin(),
                            item.getRetiredAt(),
                            item.getPredecessorItemIds(),
                            item.getIntent()
                    );
                })
                .toList();

        return new ReviewItemsResponse(
                review.getReviewVersionId(),
                changeRequestId,
                review.getProjectId(),
                review.getBaselineId(),
                List.copyOf(sources.values()),
                items,
                review.getItemRevision(),
                review.getQuestionRevision()
        );
    }

    /** 현재 유효한 질문 목록. 답변 안 된 질문도 포함하므로 C가 상태를 확인한다. */
    public List<ReviewQuestionView> getReviewQuestions(UUID reviewVersionId) {
        return buildReviewQuestions(reviewVersionId, false);
    }

    /** 이전 질문·답변 및 제외 이력을 조회한다. 분석 입력에는 사용하지 않는다. */
    public List<ReviewQuestionView> getReviewQuestionHistory(UUID reviewVersionId) {
        return buildReviewQuestions(reviewVersionId, true);
    }

    private List<ReviewQuestionView> buildReviewQuestions(UUID reviewVersionId, boolean includeHistory) {
        requireReview(reviewVersionId);
        var questions = includeHistory
                ? questionAnswerRepository.findHistoryForReview(reviewVersionId)
                : questionAnswerRepository.findAllForReview(reviewVersionId);
        return questions.stream().map(q -> {
            var item = q.getRequestItem();
            if (item != null && !reviewVersionId.equals(item.getReviewVersion().getReviewVersionId())) {
                throw new BusinessException(GlobalErrorCode.CONFLICT,
                        "질문에 연결된 항목의 검토 버전이 올바르지 않습니다.");
            }
            return new ReviewQuestionView(
                    q.getQuestionAnswerId(), item == null ? null : item.getRequestItemId(),
                    q.getQuestion(), q.getAnswer(), q.getAnsweredAt(), q.getQuestionStatus(),
                    q.getStableQuestionKey(), q.getPreviousVersion() == null ? null
                            : q.getPreviousVersion().getQuestionAnswerId(),
                    q.getCreatedAt(), q.getCreatedBy(), q.getAnsweredBy(), !q.current(),
                    q.getRetiredAt(), q.getRetiredBy(), q.getRetirementReason()
            );
        }).toList();
    }

    /**
     * 변경 요청 제목과 가장 최근 원문을 조회한다 (AI 분석 요청용).
     * 프로젝트 소속 비교와 원문 없음 처리는 호출하는 파트에서 수행한다.
     */
    public ChangeRequestSourceContext getLatestSourceContext(UUID changeRequestId) {
        requireId(changeRequestId);

        var changeRequest = changeRequestRepository.findActiveById(changeRequestId)
                .orElseThrow(() -> new BusinessException(
                        GlobalErrorCode.NOT_FOUND,
                        "변경 요청을 찾을 수 없습니다."
                ));

        var sources = requestSourceRepository.findAllByChangeRequestId(changeRequestId);
        var latest = sources.isEmpty() ? null : sources.get(sources.size() - 1);

        return new ChangeRequestSourceContext(
                changeRequest.getChangeRequestId(),
                changeRequest.getProjectId(),
                changeRequest.getChangeRequestTitle(),
                latest == null ? null : latest.getRequestSourceId(),
                latest == null ? null : latest.getRequestOriginalText(),
                latest == null ? null : latest.getReceivedAt()
        );
    }

    /** 동결 전이고 DRAFT 상태인 검토 버전만 반환한다. 아니면 예외. */
    /** 수정 가능한 초안 검토 버전이면 그 정보를, 확정·비초안이면 빈 값을 돌려준다(예외를 던지지 않는다). */
    public java.util.Optional<DraftReviewContext> findDraftReview(UUID reviewVersionId) {
        requireId(reviewVersionId);
        return reviewVersionRepository.findById(reviewVersionId)
                .filter(review -> review.getFrozenAt() == null && "DRAFT".equals(review.getReviewStatus()))
                .map(review -> new DraftReviewContext(review.getReviewVersionId(), review.getItemRevision()));
    }

    public DraftReviewContext requireDraftReview(UUID reviewVersionId) {
        requireId(reviewVersionId);

        var review = reviewVersionRepository.findById(reviewVersionId)
                .orElseThrow(() -> new BusinessException(
                        GlobalErrorCode.NOT_FOUND,
                        "검토 버전을 찾을 수 없습니다."
                ));

        if (review.getFrozenAt() != null) {
            throw new BusinessException(ChangeRequestErrorCode.REVIEW_VERSION_FROZEN);
        }
        if (!"DRAFT".equals(review.getReviewStatus())) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "초안 검토 버전만 수정할 수 있습니다.");
        }

        return new DraftReviewContext(review.getReviewVersionId(), review.getItemRevision());
    }

    /** 요청 항목 전체 저장 (AI 결과 반영용). 권한·동결·개정 번호 검사는 RequestItemService가 수행한다. */
    @Transactional
    public ReviewDetailResponse saveRequestItems(
            UUID projectId, UUID changeRequestId, UUID reviewVersionId,
            UUID actorMemberId, SaveRequestItemsRequest request
    ) {
        return requestItemServiceProvider.getObject()
                .save(projectId, changeRequestId, reviewVersionId, actorMemberId, request);
    }

    /**
     * 총괄 실행이 자기 Agent 1 결과를 검토 버전 항목으로 반영할 때 쓴다.
     * 이 항목은 같은 실행이 이어서 분석할 입력이므로 재분석 필요 표시를 새로 켜지 않는다.
     * 저장 전에 이미 켜져 있던 표시(기준선 변경·사용자 수정 등)는 그대로 둔다.
     */
    @Transactional
    public ReviewDetailResponse saveRunRequestItems(
            UUID projectId, UUID changeRequestId, UUID reviewVersionId,
            UUID actorMemberId, SaveRequestItemsRequest request
    ) {
        var changeRequest = changeRequestRepository.findActiveById(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "변경 요청을 찾을 수 없습니다."));
        boolean alreadyNeeded = Boolean.TRUE.equals(changeRequest.getNeedsReanalysis());
        var saved = saveRequestItems(projectId, changeRequestId, reviewVersionId, actorMemberId, request);
        if (!alreadyNeeded) {
            changeRequest.clearNeedsReanalysis();
        }
        return saved;
    }

    /** Resolve the immutable source represented by the captured model input, not the latest reply. */
    public SourceAnalysisReference pinAnalysisSource(
            UUID changeRequestId, String originalText, String receivedAt) {
        var matches = requestSourceRepository.findAllByChangeRequestId(changeRequestId).stream()
                .filter(source -> java.util.Objects.equals(source.getRequestOriginalText(), originalText))
                .filter(source -> receivedAt == null || receivedAt.isBlank()
                        || source.getReceivedAt().toInstant().equals(java.time.OffsetDateTime.parse(receivedAt).toInstant()))
                .toList();
        if (matches.size() != 1) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "분석 원문을 하나로 확인할 수 없습니다. 원문을 확인하고 다시 분석해 주세요.");
        }
        var source = matches.get(0);
        return new SourceAnalysisReference(source.getRequestSourceId(), source.getSourceContentHash());
    }

    /** Validate ownership/hash before either result path touches the business source. */
    public ChangeRequestSourceContext getAnalysisSource(UUID changeRequestId,
            SourceAnalysisReference reference) {
        if (reference == null || reference.requestSourceId() == null || reference.contentHash() == null) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "분석 원문 참조가 없습니다. 다시 분석해 주세요.");
        }
        var source = requestSourceRepository.findById(reference.requestSourceId())
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "분석 원문이 없습니다."));
        if (!changeRequestId.equals(source.getChangeRequest().getChangeRequestId())
                || !reference.contentHash().equals(source.getSourceContentHash())) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "분석 원문과 저장 대상이 일치하지 않습니다.");
        }
        return new ChangeRequestSourceContext(changeRequestId, source.getChangeRequest().getProjectId(),
                source.getChangeRequest().getChangeRequestTitle(), source.getRequestSourceId(),
                source.getRequestOriginalText(), source.getReceivedAt());
    }

    @Transactional
    public void updateSourceAnalysis(UUID changeRequestId,
            SourceAnalysisReference reference, String summary, String title) {
        getAnalysisSource(changeRequestId, reference);
        updateSourceAnalysis(reference.requestSourceId(), summary, title);
    }

    /** 원문 요약·제목 갱신 (AI 결과 반영용, #111·#115). 원문 자체는 바꾸지 않는다 */
    @Transactional
    public void updateSourceAnalysis(UUID requestSourceId, String summary, String title) {
        if (requestSourceId == null) {
            return;
        }
        requestSourceRepository.findById(requestSourceId).ifPresent(source -> {
            source.updateSummary(summary);
            source.updateTitle(title);
        });
    }

    /** 검토 버전 상세 (권한 검사는 호출하는 파트에서 수행한다) */
    public ReviewDetailResponse getReviewDetail(UUID projectId, UUID changeRequestId, UUID reviewVersionId) {
        return reviewQueryServiceProvider.getObject().getDetail(projectId, changeRequestId, reviewVersionId);
    }

    public List<ReviewVersionView> getReviewVersions(UUID changeRequestId) {
        requireId(changeRequestId);

        changeRequestRepository.findActiveById(changeRequestId)
                .orElseThrow(() -> new BusinessException(
                        GlobalErrorCode.NOT_FOUND,
                        "변경 요청을 찾을 수 없습니다."
                ));

        return reviewVersionRepository.findAllForChangeRequest(changeRequestId)
                .stream()
                .map(review -> {
                    validateReviewProject(review);

                    return new ReviewVersionView(
                            review.getReviewVersionId(),
                            review.getReviewVersionNo(),
                            review.getFrozenAt()
                    );
                })
                .toList();
    }

    public void validateRequestItems(
            UUID reviewVersionId,
            Collection<UUID> requestItemIds
    ) {
        if (requestItemIds == null
                || requestItemIds.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    "요청 항목 ID 목록이 올바르지 않습니다."
            );
        }

        var ids = new HashSet<>(requestItemIds);

        if (ids.size() != requestItemIds.size()) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    "요청 항목 ID가 중복되었습니다."
            );
        }

        requireReview(reviewVersionId);

        if (ids.isEmpty()) {
            return;
        }

        long count = requestItemRepository
                .countByReviewVersionReviewVersionIdAndRequestItemIdIn(
                        reviewVersionId,
                        ids
                );

        if (count != ids.size()) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    "검토 버전에 속하지 않은 요청 항목이 있습니다."
            );
        }
    }

    private ReviewVersion requireReview(UUID reviewVersionId) {
        requireId(reviewVersionId);

        var review = reviewVersionRepository
                .findWithChangeRequest(reviewVersionId)
                .orElseThrow(() -> new BusinessException(
                        GlobalErrorCode.NOT_FOUND,
                        "검토 버전을 찾을 수 없습니다."
                ));

        validateReviewProject(review);
        return review;
    }

    private void validateReviewProject(ReviewVersion review) {
        if (!review.getProjectId().equals(
                review.getChangeRequest().getProjectId()
        )) {
            throw new BusinessException(
                    GlobalErrorCode.CONFLICT,
                    "검토 버전의 프로젝트 정보가 올바르지 않습니다."
            );
        }
    }

    private void requireId(UUID id) {
        if (id == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
    }
}
