package com.weave.changerequest.facade;

import com.weave.changerequest.dto.AddRequestSourceRequest;
import com.weave.changerequest.dto.CreateChangeRequestRequest;
import com.weave.changerequest.dto.CreateReviewVersionRequest;
import com.weave.changerequest.dto.ExternalMailIntakeResult;
import com.weave.changerequest.dto.ExternalMailSource;
import com.weave.changerequest.dto.ExternalThreadContext;
import com.weave.changerequest.dto.PreviousRequestContext;
import com.weave.changerequest.dto.ThreadItemChange;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.ProgressStatuses;
import com.weave.changerequest.entity.RequestItem;
import com.weave.changerequest.entity.RequestAttachment;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestAttachmentRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.changerequest.service.ChangeRequestService;
import com.weave.changerequest.service.RequestItemService;
import com.weave.changerequest.service.RequestSourceService;
import com.weave.changerequest.service.ReviewVersionService;
import com.weave.global.exception.BusinessException;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.global.exception.GlobalErrorCode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 외부 메일 자동 수집(#111)용 변경 요청 진입점. 다른 파트(mail, common.ai)는 이 facade만 쓴다.
 * 권한 검사는 기존 서비스(CR 생성·원문 추가·검토 버전 생성)가 작업 주체(actor) 기준으로 수행한다.
 */
@Component
@Transactional(readOnly = true)
public class ExternalMailIntakeFacade {

    public static final String CLOSED = "CLOSED";
    public static final String DISMISSED = ProgressStatuses.DISMISSED;
    /** ai-agent 메일 의도 분류의 변경요청 값 */
    public static final String CHANGE_REQUEST_INTENT = "CHANGE_REQUEST";
    /** 답장·처리가 필요한 메일 의도 (변경요청·문의·일정 조율). 그 외(단순 회신·기타)는 DISMISSED (#147) */
    public static final Set<String> ACTIONABLE_INTENTS = Set.of(CHANGE_REQUEST_INTENT, "INQUIRY", "SCHEDULE");
    static final String DEFAULT_PRIORITY = "NORMAL";
    static final String NO_SUBJECT = "(제목 없음)";
    /** 회신 맥락에 넣을 이전 메일 수 상한 (최근 것부터) */
    static final int MAX_THREAD_MESSAGES = 5;
    /** Agent 1이 받는 항목 유형 (그 외 유형은 맥락에서 뺀다) */
    /** 회신 재분석 시 이전 항목을 거슬러 올라가는 최대 단계 (같은 회신을 여러 번 재분석한 경우) */
    static final int MAX_PREDECESSOR_DEPTH = 10;
    static final Set<String> AGENT_ITEM_TYPES = Set.of("function", "constraint", "deadline", "dependency", "question");

    private final ChangeRequestRepository changeRequestRepository;
    private final RequestSourceRepository requestSourceRepository;
    private final RequestItemRepository requestItemRepository;
    private final RequestAttachmentRepository requestAttachmentRepository;
    private final ObjectProvider<ChangeRequestService> changeRequestService;
    private final ObjectProvider<RequestSourceService> requestSourceService;
    private final ObjectProvider<ReviewVersionService> reviewVersionService;
    private final ObjectProvider<RequestItemService> requestItemService;
    private final ChangeProjectGateway projectFacade;
    private final String initialProgressStatus;

    public ExternalMailIntakeFacade(
            ChangeRequestRepository changeRequestRepository,
            RequestSourceRepository requestSourceRepository,
            RequestItemRepository requestItemRepository,
            RequestAttachmentRepository requestAttachmentRepository,
            ObjectProvider<ChangeRequestService> changeRequestService,
            ObjectProvider<RequestSourceService> requestSourceService,
            ObjectProvider<ReviewVersionService> reviewVersionService,
            ObjectProvider<RequestItemService> requestItemService,
            ChangeProjectGateway projectFacade,
            @Value("${weave.changerequest.initial-progress-status:RECEIVED}") String initialProgressStatus
    ) {
        this.changeRequestRepository = changeRequestRepository;
        this.requestSourceRepository = requestSourceRepository;
        this.requestItemRepository = requestItemRepository;
        this.requestAttachmentRepository = requestAttachmentRepository;
        this.changeRequestService = changeRequestService;
        this.requestSourceService = requestSourceService;
        this.reviewVersionService = reviewVersionService;
        this.requestItemService = requestItemService;
        this.projectFacade = projectFacade;
        this.initialProgressStatus = initialProgressStatus;
    }

    public String initialProgressStatus() {
        return initialProgressStatus;
    }

    public boolean isAlreadyCollected(String messageId) {
        return requestSourceRepository.existsByExternalMessageId(messageId);
    }

    /**
     * 외부 메일을 원문으로 등록한다. 같은 스레드의 CR이 있으면 원문을 추가하고(회신), 없으면 CR을 새로 만든다.
     * 끝나면 Agent 1을 돌릴 초안 검토 버전을 함께 돌려준다.
     * 프로젝트에 기준선(ACTIVE)이 아직 없으면 검토 버전을 만들 수 없으므로 원문만 저장하고 reviewVersionId는 null.
     */
    @Transactional
    public ExternalMailIntakeResult register(UUID projectId, UUID actorMemberId, ExternalMailSource mail) {
        Optional<ChangeRequest> threadCr = Optional.ofNullable(mail.threadId())
                .flatMap(requestSourceRepository::findFirstByExternalThreadIdAndChangeRequestDeletedAtIsNullOrderByCreatedAtDesc)
                .map(RequestSource::getChangeRequest)
                .filter(cr -> projectId.equals(cr.getProjectId()))
                // 고객 회신 메일을 보내 완료된 요청에 다시 온 회신은 견적에 대한 새 의견이라 새 변경 요청으로 만든다
                .filter(cr -> !CLOSED.equals(cr.getProgressStatus()));
        return threadCr.isPresent()
                ? addReply(threadCr.get(), actorMemberId, mail)
                : createNew(projectId, actorMemberId, mail);
    }

    @Transactional
    public void recordMailMasking(ExternalMailIntakeResult result, String status, String maskedBody) {
        var source = requestSourceRepository.findById(result.requestSourceId())
                .filter(s -> result.changeRequestId().equals(s.getChangeRequest().getChangeRequestId())
                        && result.projectId().equals(s.getChangeRequest().getProjectId()))
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        source.recordMailMasking(status, maskedBody);
    }

    private ExternalMailIntakeResult createNew(UUID projectId, UUID actorMemberId, ExternalMailSource mail) {
        var created = changeRequestService.getObject().create(projectId, actorMemberId, initialProgressStatus,
                new CreateChangeRequestRequest(title(mail.subject()), null, DEFAULT_PRIORITY, mail.originalText(),
                        truncate(mail.requester(), 500), truncate(mail.recipient(), 500), mail.channel(),
                        mail.receivedAt(), List.of()));
        link(created.requestSourceId(), mail);
        UUID reviewVersionId = projectFacade.hasActiveBaseline(projectId)
                ? reviewVersionService.getObject().create(projectId, created.changeRequestId(), actorMemberId,
                        new CreateReviewVersionRequest(null)).reviewVersionId()
                : null;
        return new ExternalMailIntakeResult(projectId, created.changeRequestId(), created.requestSourceId(),
                reviewVersionId, false, created.progressStatus());
    }

    private ExternalMailIntakeResult addReply(ChangeRequest cr, UUID actorMemberId, ExternalMailSource mail) {
        UUID projectId = cr.getProjectId();
        var added = requestSourceService.getObject().add(projectId, cr.getChangeRequestId(), actorMemberId,
                new AddRequestSourceRequest(mail.originalText(), truncate(mail.requester(), 500),
                        truncate(mail.recipient(), 500), mail.channel(), mail.receivedAt(), List.of()));
        link(added.requestSourceId(), mail);

        // 현재 검토 버전이 초안이면 그대로 쓰고, 동결됐으면 항목을 복사한 새 초안을 만든다
        var current = cr.getReviewVersion();
        UUID reviewVersionId;
        if (current != null && current.getFrozenAt() == null && "DRAFT".equals(current.getReviewStatus())) {
            reviewVersionId = current.getReviewVersionId();
        } else if (!projectFacade.hasActiveBaseline(projectId)) {
            reviewVersionId = null;
        } else {
            reviewVersionId = reviewVersionService.getObject().create(projectId, cr.getChangeRequestId(), actorMemberId,
                    new CreateReviewVersionRequest(current == null ? null : current.getReviewVersionId()))
                    .reviewVersionId();
        }
        return new ExternalMailIntakeResult(projectId, cr.getChangeRequestId(), added.requestSourceId(),
                reviewVersionId, true, cr.getProgressStatus());
    }

    /**
     * 최신 원문이 자동 수집한 회신(같은 CR에 이전 원문이 있음)인지.
     * 회신 분석 결과는 이전 원문의 항목을 지우지 않고 덧붙인다.
     */
    public boolean isExternalReply(UUID changeRequestId) {
        List<RequestSource> sources = requestSourceRepository.findAllByChangeRequestId(changeRequestId);
        return sources.size() > 1 && sources.get(sources.size() - 1).getExternalMessageId() != null;
    }

    /** 자동 수집으로 만들어진 CR인지 (첫 원문이 외부 메일) */
    public boolean isExternalMailRequest(UUID changeRequestId) {
        List<RequestSource> sources = requestSourceRepository.findAllByChangeRequestId(changeRequestId);
        return !sources.isEmpty() && sources.get(0).getExternalMessageId() != null;
    }

    /**
     * 최신 원문에서 나온 새 항목을 덧붙인다. 다른 원문의 현재 항목은 그대로 유지하고(변경 없음으로 저장),
     * 최신 원문에 이미 연결된 항목만 새 결과로 바꾼다.
     */
    @Transactional
    public void appendRequestItems(UUID projectId, UUID changeRequestId, UUID reviewVersionId, UUID actorMemberId,
                                   long expectedItemRevision, UUID latestSourceId, String reason,
                                   List<SaveRequestItemsRequest.Item> newItems) {
        List<SaveRequestItemsRequest.Item> merged = new ArrayList<>(baseItems(reviewVersionId, latestSourceId).values());
        merged.addAll(newItems);
        requestItemService.getObject().save(projectId, changeRequestId, reviewVersionId, actorMemberId,
                new SaveRequestItemsRequest(expectedItemRevision, reason, merged));
        if (!newItems.isEmpty()) {
            requestSourceRepository.markItemChanged(latestSourceId);
        }
    }

    /**
     * 회신이면 Agent 1에 줄 맥락: 최신 원문을 뺀 이전 메일(최근 5통)의 요약(없으면 원문)과 검토 버전의 현재 유효 항목.
     * 회신이 아니면 empty — 첫 메일·수동 원문은 지금처럼 원문만 분석한다.
     */
    public Optional<ExternalThreadContext> getThreadContext(UUID changeRequestId, UUID reviewVersionId) {
        List<RequestSource> sources = requestSourceRepository.findAllByChangeRequestId(changeRequestId);
        if (sources.size() < 2 || sources.get(sources.size() - 1).getExternalMessageId() == null) {
            return Optional.empty();
        }
        List<RequestSource> previous = sources.subList(Math.max(0, sources.size() - 1 - MAX_THREAD_MESSAGES),
                sources.size() - 1);
        List<ExternalThreadContext.Message> messages = previous.stream()
                .map(s -> new ExternalThreadContext.Message(
                        s.getExternalMessageId() != null ? s.getExternalMessageId() : s.getRequestSourceId().toString(),
                        // 요약이 있으면 요약만 보낸다 (원문 전체 대신). 요약 전 원문은 본문으로 대체
                        s.getReceivedAt(), s.getSummary() != null ? s.getSummary() : s.getRequestOriginalText()))
                .toList();
        UUID latestSourceId = sources.get(sources.size() - 1).getRequestSourceId();
        // 최신 원문(분석 대상)을 분석하기 전 상태의 항목을 준다 — 반영할 때도 같은 기준에서 새 결과로 바뀐다
        List<ExternalThreadContext.Item> items = baseItems(reviewVersionId, latestSourceId).values().stream()
                .filter(i -> i.itemType() != null && AGENT_ITEM_TYPES.contains(i.itemType().toLowerCase()))
                .map(i -> new ExternalThreadContext.Item(i.requestItemId(), i.itemType().toLowerCase(), i.content()))
                .toList();
        return Optional.of(new ExternalThreadContext(messages, items));
    }

    /**
     * 완료된 요청에 고객이 다시 회신해 새로 만든 요청이면, 같은 스레드의 이전 완료 요청과 그 고객 메일(최근 5통 요약).
     * 원문이 하나(새 요청)이고 외부 스레드로 수집된 경우만. 그 외는 empty
     */
    public Optional<PreviousRequestContext> getPreviousRequestContext(UUID changeRequestId) {
        List<RequestSource> sources = requestSourceRepository.findAllByChangeRequestId(changeRequestId);
        if (sources.size() != 1 || sources.get(0).getExternalThreadId() == null) {
            return Optional.empty();
        }
        RequestSource own = sources.get(0);
        UUID projectId = own.getChangeRequest().getProjectId();
        return requestSourceRepository
                .findAllByExternalThreadIdAndChangeRequestDeletedAtIsNullOrderByCreatedAtDesc(own.getExternalThreadId()).stream()
                .map(RequestSource::getChangeRequest)
                .filter(cr -> !changeRequestId.equals(cr.getChangeRequestId()) && projectId.equals(cr.getProjectId())
                        && CLOSED.equals(cr.getProgressStatus()))
                .findFirst()
                .map(previous -> {
                    List<RequestSource> prior = requestSourceRepository.findAllByChangeRequestId(previous.getChangeRequestId());
                    List<ExternalThreadContext.Message> messages = prior.subList(Math.max(0, prior.size() - MAX_THREAD_MESSAGES), prior.size())
                            .stream()
                            .map(s -> new ExternalThreadContext.Message(
                                    s.getExternalMessageId() != null ? s.getExternalMessageId() : s.getRequestSourceId().toString(),
                                    s.getReceivedAt(), s.getSummary() != null ? s.getSummary() : s.getRequestOriginalText()))
                            .toList();
                    return new PreviousRequestContext(previous.getChangeRequestId(), messages);
                });
    }

    /**
     * 회신 분석 결과 반영: NEW는 추가, UPDATE는 대상 항목을 이어받는 새 항목으로 교체(predecessor로 이력 연결),
     * RETRACT는 대상 항목을 목록에서 뺀다(retire). 언급되지 않은 항목(수동 추가 포함)은 그대로 둔다.
     * 최신 원문에 이미 연결된 항목(같은 회신의 이전 분석 결과)은 새 결과로 바뀐다. 대상이 없으면 NEW로 본다.
     */
    @Transactional
    public void applyThreadItems(UUID projectId, UUID changeRequestId, UUID reviewVersionId, UUID actorMemberId,
                                 long expectedItemRevision, UUID latestSourceId, String reason,
                                 List<ThreadItemChange> changes) {
        Map<UUID, SaveRequestItemsRequest.Item> kept = baseItems(reviewVersionId, latestSourceId);
        List<SaveRequestItemsRequest.Item> added = new ArrayList<>();
        boolean retracted = false;
        for (ThreadItemChange change : changes) {
            boolean targetExists = change.targetItemId() != null && kept.containsKey(change.targetItemId());
            switch (targetExists ? change.action() : ThreadItemChange.Action.NEW) {
                case RETRACT -> retracted |= kept.remove(change.targetItemId()) != null;
                case UPDATE -> {
                    // 대상 항목을 빼고 새 항목이 그 항목을 잇는다(predecessor) — 이력은 연결되고 항목 키는 새로 받는다
                    kept.remove(change.targetItemId());
                    SaveRequestItemsRequest.Item n = change.item();
                    added.add(new SaveRequestItemsRequest.Item(null, n.itemType(), n.content(), n.requestSourceId(),
                            n.sourceStart(), n.sourceEnd(), List.of(change.targetItemId()), n.changeKind(), n.intent()));
                }
                case NEW -> {
                    if (change.action() != ThreadItemChange.Action.RETRACT) {
                        added.add(change.item());
                    }
                }
            }
        }
        List<SaveRequestItemsRequest.Item> merged = new ArrayList<>(kept.values());
        merged.addAll(added);
        requestItemService.getObject().save(projectId, changeRequestId, reviewVersionId, actorMemberId,
                new SaveRequestItemsRequest(expectedItemRevision, reason, merged));
        // 항목을 추가·수정·철회했으면 알린다 (인사 등 항목 변화가 없는 회신은 알리지 않는다)
        if (!added.isEmpty() || retracted) {
            requestSourceRepository.markItemChanged(latestSourceId);
        }
    }

    /**
     * 최신 원문(회신)을 분석하기 전 상태의 현재 항목. 키는 현재 항목 ID다.
     * - 다른 원문·수동 항목은 그대로 둔다.
     * - 최신 원문의 이전 분석이 기존 항목을 수정(UPDATE)한 결과는 수정 전 항목 내용으로 되돌린다.
     *   이렇게 해야 같은 회신을 다시 분석해도 원래 항목이 맥락·반영 대상에서 사라지지 않는다.
     *   (ID는 현재 항목을 쓴다 — 저장 시 이전 항목은 현재 목록에 있어야 하므로)
     * - 최신 원문에서 새로 나온 항목은 뺀다 (새 결과로 바뀐다).
     */
    private Map<UUID, SaveRequestItemsRequest.Item> baseItems(UUID reviewVersionId, UUID latestSourceId) {
        Map<UUID, SaveRequestItemsRequest.Item> base = new LinkedHashMap<>();
        for (RequestItem item : requestItemRepository.findAllForReview(reviewVersionId)) {
            RequestItem origin = fromLatest(item, latestSourceId) ? priorVersion(item, latestSourceId) : item;
            if (origin == null) {
                continue;
            }
            UUID sourceId = origin.getRequestSource() == null ? null : origin.getRequestSource().getRequestSourceId();
            base.put(item.getRequestItemId(), new SaveRequestItemsRequest.Item(item.getRequestItemId(),
                    origin.getItemType(), origin.getContent(), sourceId, origin.getSourceStart(), origin.getSourceEnd(),
                    null, origin.getChangeKind(), origin.getIntent()));
        }
        return base;
    }

    /** 최신 원문에서 나온 항목이면 이전 항목을 따라가 최신 원문 분석 전의 항목을 찾는다. 새로 나온 항목이면 null */
    private RequestItem priorVersion(RequestItem item, UUID latestSourceId) {
        RequestItem current = item;
        for (int depth = 0; depth < MAX_PREDECESSOR_DEPTH && fromLatest(current, latestSourceId); depth++) {
            List<UUID> parents = current.getPredecessorItemIds();
            if (parents == null || parents.size() != 1) {
                return null;
            }
            current = requestItemRepository.findById(parents.get(0)).orElse(null);
            if (current == null) {
                return null;
            }
        }
        return fromLatest(current, latestSourceId) ? null : current;
    }

    private static boolean fromLatest(RequestItem item, UUID latestSourceId) {
        return item.getRequestSource() != null && latestSourceId.equals(item.getRequestSource().getRequestSourceId());
    }

    public String getProgressStatus(UUID changeRequestId) {
        return require(changeRequestId).getProgressStatus();
    }

    /** 판정이 확정(최종 승인)된 요청인지. 확정된 요청은 고객 회신이 와도 재분석하지 않는다 */
    public boolean isJudgmentConfirmed(UUID changeRequestId) {
        return changeRequestRepository.hasFrozenReview(changeRequestId);
    }

    public boolean isDismissed(UUID changeRequestId) {
        return ProgressStatuses.DISMISSED.equals(getProgressStatus(changeRequestId));
    }

    /**
     * 수집 메일 의도 분류 결과를 반영한다 (#85).
     * <ul>
     *   <li>검토 필요: 결과만 기록. 제외돼 있던 CR이면 사람이 보도록 초기 상태로 되돌린다</li>
     *   <li>답장·처리 필요(변경요청·문의·일정 조율): 제외돼 있던 CR이면 초기 상태로 복원</li>
     *   <li>그 외(단순 회신·기타): DISMISSED (진행 중인 CR은 바꾸지 않는다 — 호출하는 쪽이 새 CR·제외 CR에만 쓴다)</li>
     * </ul>
     * @param intent null이면 분류 실패 (검토 필요로 본다)
     * @return 반영 후 진행 상태
     */
    @Transactional
    public String applyIntake(UUID changeRequestId, String intent, Double confidence, String reason,
                              boolean reviewRequired) {
        return applyIntake(changeRequestId, intent, confidence, reason, reviewRequired, null);
    }

    @Transactional
    public String applyIntake(UUID changeRequestId, String intent, Double confidence, String reason,
                              boolean reviewRequired, String maskingStatus) {
        ChangeRequest cr = require(changeRequestId);
        boolean review = reviewRequired || intent == null;
        cr.recordIntake(intent, confidence, reason, review);
        cr.recordIntakeMaskingStatus(maskingStatus);
        boolean actionable = intent != null && ACTIONABLE_INTENTS.contains(intent);
        if (review || actionable) {
            if (ProgressStatuses.DISMISSED.equals(cr.getProgressStatus())) {
                cr.changeProgressStatus(initialProgressStatus);
            }
        } else {
            cr.changeProgressStatus(ProgressStatuses.DISMISSED);
        }
        return cr.getProgressStatus();
    }

    /** 회신 재분류용: 최신 원문을 뺀 이전 메일 요약(최근 5통, 요약 전이면 원문). 이전 메일이 없으면 null */
    public String getThreadSummary(UUID changeRequestId) {
        List<RequestSource> sources = requestSourceRepository.findAllByChangeRequestId(changeRequestId);
        if (sources.size() < 2) {
            return null;
        }
        return sources.subList(Math.max(0, sources.size() - 1 - MAX_THREAD_MESSAGES), sources.size() - 1).stream()
                .map(s -> s.getSummary() != null ? s.getSummary() : truncate(s.getRequestOriginalText(), 1000))
                .reduce((a, b) -> a + "\n---\n" + b)
                .orElse(null);
    }

    /** 이전 방식(#111)으로 종결했던 CR에 기능 요청 회신이 옴: 초기 상태로 재개 */
    @Transactional
    public void reopen(UUID changeRequestId) {
        require(changeRequestId).changeProgressStatus(initialProgressStatus);
    }

    /** 오케스트레이션 자동 시작 실패 사유를 남긴다 (#90). 화면은 변경 요청 조회 응답으로 본다 */
    @Transactional
    public void recordAutoStartFailure(UUID changeRequestId, String reason) {
        require(changeRequestId).recordAutoStartFailure(reason);
    }

    @Transactional
    public void clearAutoStartFailure(UUID changeRequestId) {
        require(changeRequestId).clearAutoStartFailure();
    }

    @Transactional
    public void markNeedsReanalysis(UUID changeRequestId) {
        require(changeRequestId).markNeedsReanalysis();
    }

    /**
     * 원문에 외부 메시지를 연결하고 첨부파일을 붙인다.
     * 첨부는 project-service가 이 프로젝트 문서함에 막 저장한 파일이라 별도 검증 없이 연결한다
     */
    private void link(UUID requestSourceId, ExternalMailSource mail) {
        RequestSource source = requestSourceRepository.findById(requestSourceId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        source.linkExternalMessage(mail.messageId(), mail.threadId());
        if (!mail.attachmentFileObjectIds().isEmpty()) {
            requestAttachmentRepository.saveAll(mail.attachmentFileObjectIds().stream()
                    .map(fileObjectId -> RequestAttachment.create(source, fileObjectId)).toList());
        }
    }

    private ChangeRequest require(UUID changeRequestId) {
        return changeRequestRepository.findActiveById(changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "변경 요청을 찾을 수 없습니다."));
    }

    static String title(String subject) {
        String t = subject == null || subject.isBlank() ? NO_SUBJECT : subject.strip();
        return truncate(t, 500);
    }

    static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }
}
