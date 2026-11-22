package com.weave.changerequest.facade;

import com.weave.changerequest.dto.AddRequestSourceRequest;
import com.weave.changerequest.dto.CreateChangeRequestRequest;
import com.weave.changerequest.dto.CreateReviewVersionRequest;
import com.weave.changerequest.dto.ExternalMailIntakeResult;
import com.weave.changerequest.dto.ExternalMailSource;
import com.weave.changerequest.dto.ExternalThreadContext;
import com.weave.changerequest.dto.ThreadItemChange;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.RequestItem;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.changerequest.service.ChangeRequestService;
import com.weave.changerequest.service.RequestItemService;
import com.weave.changerequest.service.RequestSourceService;
import com.weave.changerequest.service.ReviewVersionService;
import com.weave.global.exception.BusinessException;
import com.weave.project.facade.ProjectFacade;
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
    static final String DEFAULT_PRIORITY = "NORMAL";
    static final String NO_SUBJECT = "(제목 없음)";
    /** 회신 맥락에 넣을 이전 메일 수 상한 (최근 것부터) */
    static final int MAX_THREAD_MESSAGES = 5;
    /** Agent 1이 받는 항목 유형 (그 외 유형은 맥락에서 뺀다) */
    static final Set<String> AGENT_ITEM_TYPES = Set.of("function", "constraint", "deadline", "dependency", "question");

    private final ChangeRequestRepository changeRequestRepository;
    private final RequestSourceRepository requestSourceRepository;
    private final RequestItemRepository requestItemRepository;
    private final ObjectProvider<ChangeRequestService> changeRequestService;
    private final ObjectProvider<RequestSourceService> requestSourceService;
    private final ObjectProvider<ReviewVersionService> reviewVersionService;
    private final ObjectProvider<RequestItemService> requestItemService;
    private final ProjectFacade projectFacade;
    private final String initialProgressStatus;

    public ExternalMailIntakeFacade(
            ChangeRequestRepository changeRequestRepository,
            RequestSourceRepository requestSourceRepository,
            RequestItemRepository requestItemRepository,
            ObjectProvider<ChangeRequestService> changeRequestService,
            ObjectProvider<RequestSourceService> requestSourceService,
            ObjectProvider<ReviewVersionService> reviewVersionService,
            ObjectProvider<RequestItemService> requestItemService,
            ProjectFacade projectFacade,
            @Value("${weave.changerequest.initial-progress-status:RECEIVED}") String initialProgressStatus
    ) {
        this.changeRequestRepository = changeRequestRepository;
        this.requestSourceRepository = requestSourceRepository;
        this.requestItemRepository = requestItemRepository;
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
                .flatMap(requestSourceRepository::findFirstByExternalThreadIdOrderByCreatedAtAsc)
                .map(RequestSource::getChangeRequest)
                .filter(cr -> projectId.equals(cr.getProjectId()));
        return threadCr.isPresent()
                ? addReply(threadCr.get(), actorMemberId, mail)
                : createNew(projectId, actorMemberId, mail);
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
        List<SaveRequestItemsRequest.Item> merged = new ArrayList<>();
        for (RequestItem item : requestItemRepository.findAllForReview(reviewVersionId)) {
            UUID sourceId = item.getRequestSource() == null ? null : item.getRequestSource().getRequestSourceId();
            if (latestSourceId.equals(sourceId)) {
                continue;
            }
            merged.add(new SaveRequestItemsRequest.Item(item.getRequestItemId(), item.getItemType(), item.getContent(),
                    sourceId, item.getSourceStart(), item.getSourceEnd(), null, item.getChangeKind()));
        }
        merged.addAll(newItems);
        requestItemService.getObject().save(projectId, changeRequestId, reviewVersionId, actorMemberId,
                new SaveRequestItemsRequest(expectedItemRevision, reason, merged));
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
        // 최신 원문(분석 대상)에서 이미 나온 항목은 빼고 준다 — 반영할 때도 새 결과로 바뀐다
        List<ExternalThreadContext.Item> items = requestItemRepository.findAllForReview(reviewVersionId).stream()
                .filter(i -> i.getRequestSource() == null
                        || !latestSourceId.equals(i.getRequestSource().getRequestSourceId()))
                .filter(i -> i.getItemType() != null && AGENT_ITEM_TYPES.contains(i.getItemType().toLowerCase()))
                .map(i -> new ExternalThreadContext.Item(i.getRequestItemId(), i.getItemType().toLowerCase(), i.getContent()))
                .toList();
        return Optional.of(new ExternalThreadContext(messages, items));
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
        Map<UUID, SaveRequestItemsRequest.Item> kept = new LinkedHashMap<>();
        for (RequestItem item : requestItemRepository.findAllForReview(reviewVersionId)) {
            UUID sourceId = item.getRequestSource() == null ? null : item.getRequestSource().getRequestSourceId();
            if (latestSourceId.equals(sourceId)) {
                continue;
            }
            kept.put(item.getRequestItemId(), new SaveRequestItemsRequest.Item(item.getRequestItemId(),
                    item.getItemType(), item.getContent(), sourceId, item.getSourceStart(), item.getSourceEnd(),
                    null, item.getChangeKind()));
        }
        List<SaveRequestItemsRequest.Item> added = new ArrayList<>();
        for (ThreadItemChange change : changes) {
            boolean targetExists = change.targetItemId() != null && kept.containsKey(change.targetItemId());
            switch (targetExists ? change.action() : ThreadItemChange.Action.NEW) {
                case RETRACT -> kept.remove(change.targetItemId());
                case UPDATE -> {
                    // 대상 항목을 빼고 새 항목이 그 항목을 잇는다(predecessor) — 이력은 연결되고 항목 키는 새로 받는다
                    kept.remove(change.targetItemId());
                    SaveRequestItemsRequest.Item n = change.item();
                    added.add(new SaveRequestItemsRequest.Item(null, n.itemType(), n.content(), n.requestSourceId(),
                            n.sourceStart(), n.sourceEnd(), List.of(change.targetItemId()), n.changeKind()));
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
    }

    public String getProgressStatus(UUID changeRequestId) {
        return require(changeRequestId).getProgressStatus();
    }

    /** 변경 요청이 아닌 메일: 종결 */
    @Transactional
    public void close(UUID changeRequestId) {
        require(changeRequestId).changeProgressStatus(CLOSED);
    }

    /** 종결했던 CR에 기능 요청 회신이 옴: 초기 상태로 재개 */
    @Transactional
    public void reopen(UUID changeRequestId) {
        require(changeRequestId).changeProgressStatus(initialProgressStatus);
    }

    @Transactional
    public void markNeedsReanalysis(UUID changeRequestId) {
        require(changeRequestId).markNeedsReanalysis();
    }

    private void link(UUID requestSourceId, ExternalMailSource mail) {
        requestSourceRepository.findById(requestSourceId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND))
                .linkExternalMessage(mail.messageId(), mail.threadId());
    }

    private ChangeRequest require(UUID changeRequestId) {
        return changeRequestRepository.findById(changeRequestId)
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
