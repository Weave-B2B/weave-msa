package com.weave.changerequest.facade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.changerequest.dto.AddRequestSourceRequest;
import com.weave.changerequest.dto.AddRequestSourceResponse;
import com.weave.changerequest.dto.CreateChangeRequestRequest;
import com.weave.changerequest.dto.CreateChangeRequestResponse;
import com.weave.changerequest.dto.CreateReviewVersionRequest;
import com.weave.changerequest.dto.CreateReviewVersionResponse;
import com.weave.changerequest.dto.ExternalMailIntakeResult;
import com.weave.changerequest.dto.ExternalMailSource;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.RequestItem;
import com.weave.changerequest.entity.RequestAttachment;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.entity.ReviewVersion;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestAttachmentRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.changerequest.service.ChangeRequestService;
import com.weave.changerequest.service.RequestItemService;
import com.weave.changerequest.service.RequestSourceService;
import com.weave.changerequest.service.ReviewVersionService;
import com.weave.change.integration.ChangeProjectGateway;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

class ExternalMailIntakeFacadeTest {

    private final ChangeRequestRepository crRepo = mock(ChangeRequestRepository.class);
    private final RequestSourceRepository sourceRepo = mock(RequestSourceRepository.class);
    private final RequestItemRepository itemRepo = mock(RequestItemRepository.class);
    private final RequestAttachmentRepository attachmentRepo = mock(RequestAttachmentRepository.class);
    private final ChangeRequestService crService = mock(ChangeRequestService.class);
    private final RequestSourceService sourceService = mock(RequestSourceService.class);
    private final ReviewVersionService reviewService = mock(ReviewVersionService.class);
    private final RequestItemService itemService = mock(RequestItemService.class);
    private final ChangeProjectGateway projectFacade = mock(ChangeProjectGateway.class);
    private ExternalMailIntakeFacade facade;

    private final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
    private final UUID projectId = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final UUID crId = UUID.randomUUID();
    private final UUID sourceId = UUID.randomUUID();
    private final UUID reviewId = UUID.randomUUID();

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T bean) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getObject()).thenReturn(bean);
        return p;
    }

    @BeforeEach
    void setUp() {
        facade = new ExternalMailIntakeFacade(crRepo, sourceRepo, itemRepo, attachmentRepo, provider(crService), provider(sourceService),
                provider(reviewService), provider(itemService), projectFacade, "RECEIVED");
        when(projectFacade.hasActiveBaseline(projectId)).thenReturn(true);
    }

    private ExternalMailSource mail(String subject) {
        return new ExternalMailSource("GMAIL_AUTO", "m1", "t1", subject, "결제 기능을 추가해 주세요.",
                "Client <client@example.com>", "pm@weave.io", now, List.of());
    }

    /** 저장된 원문 (linkExternalMessage가 실제로 기록되는지 보기 위해 실제 엔티티 사용) */
    private RequestSource savedSource(ChangeRequest cr) {
        RequestSource s = RequestSource.create(cr, "본문", null, null, "GMAIL_AUTO", now, "h", now, actor);
        when(sourceRepo.findById(sourceId)).thenReturn(Optional.of(s));
        return s;
    }

    private ChangeRequest threadCr(UUID project, ReviewVersion current, String status) {
        ChangeRequest cr = mock(ChangeRequest.class);
        when(cr.getChangeRequestId()).thenReturn(crId);
        when(cr.getProjectId()).thenReturn(project);
        when(cr.getReviewVersion()).thenReturn(current);
        when(cr.getProgressStatus()).thenReturn(status);
        RequestSource first = mock(RequestSource.class);
        when(first.getChangeRequest()).thenReturn(cr);
        when(sourceRepo.findFirstByExternalThreadIdAndChangeRequestDeletedAtIsNullOrderByCreatedAtDesc("t1")).thenReturn(Optional.of(first));
        return cr;
    }

    private ReviewVersion review(boolean frozen, String status) {
        ReviewVersion rv = mock(ReviewVersion.class);
        when(rv.getReviewVersionId()).thenReturn(reviewId);
        when(rv.getFrozenAt()).thenReturn(frozen ? now : null);
        when(rv.getReviewStatus()).thenReturn(status);
        return rv;
    }

    private void stubCreate() {
        when(crService.create(eq(projectId), eq(actor), eq("RECEIVED"), any()))
                .thenReturn(new CreateChangeRequestResponse(crId, "CR-1", sourceId, "RECEIVED", now));
        when(reviewService.create(eq(projectId), eq(crId), eq(actor), any()))
                .thenReturn(new CreateReviewVersionResponse(crId, reviewId, 1, UUID.randomUUID(), "DRAFT", null, 0, now));
    }

    @Test
    @DisplayName("같은 스레드가 없으면 CR을 새로 만들고 외부 ID를 원문에 기록한 뒤 첫 초안 검토 버전을 만든다")
    void createsNewChangeRequest() {
        stubCreate();
        RequestSource source = savedSource(mock(ChangeRequest.class));

        ExternalMailIntakeResult result = facade.register(projectId, actor, mail("결제 기능 추가 요청"));

        ArgumentCaptor<CreateChangeRequestRequest> captor = ArgumentCaptor.forClass(CreateChangeRequestRequest.class);
        verify(crService).create(eq(projectId), eq(actor), eq("RECEIVED"), captor.capture());
        assertThat(captor.getValue().title()).isEqualTo("결제 기능 추가 요청");
        assertThat(captor.getValue().priority()).isEqualTo("NORMAL");
        assertThat(captor.getValue().channel()).isEqualTo("GMAIL_AUTO");
        assertThat(source.getExternalMessageId()).isEqualTo("m1");
        assertThat(source.getExternalThreadId()).isEqualTo("t1");
        verify(reviewService).create(projectId, crId, actor, new CreateReviewVersionRequest(null));
        assertThat(result.reply()).isFalse();
        assertThat(result.reviewVersionId()).isEqualTo(reviewId);
    }

    @Test
    @DisplayName("기준선이 없으면 CR·원문만 만들고 검토 버전은 만들지 않는다 (reviewVersionId = null)")
    void skipsReviewWithoutBaseline() {
        stubCreate();
        savedSource(mock(ChangeRequest.class));
        when(projectFacade.hasActiveBaseline(projectId)).thenReturn(false);

        ExternalMailIntakeResult result = facade.register(projectId, actor, mail("요청"));

        assertThat(result.reviewVersionId()).isNull();
        verify(reviewService, never()).create(any(), any(), any(), any());
    }

    @Test
    @DisplayName("제목이 없으면 '(제목 없음)', 500자를 넘으면 자른다")
    void titleFallbackAndTruncate() {
        assertThat(ExternalMailIntakeFacade.title("  ")).isEqualTo("(제목 없음)");
        assertThat(ExternalMailIntakeFacade.title(null)).isEqualTo("(제목 없음)");
        assertThat(ExternalMailIntakeFacade.title("가".repeat(600))).hasSize(500);
    }

    @Test
    @DisplayName("같은 스레드의 CR이 있으면 원문을 추가하고, 현재 초안 검토 버전을 그대로 쓴다 (회신)")
    void addsReplyToDraftReview() {
        ChangeRequest cr = threadCr(projectId, review(false, "DRAFT"), "IN_REVIEW");
        RequestSource source = savedSource(cr);
        when(sourceService.add(eq(projectId), eq(crId), eq(actor), any()))
                .thenReturn(new AddRequestSourceResponse(crId, sourceId, List.of(), now));

        ExternalMailIntakeResult result = facade.register(projectId, actor, mail("Re: 결제 기능"));

        ArgumentCaptor<AddRequestSourceRequest> captor = ArgumentCaptor.forClass(AddRequestSourceRequest.class);
        verify(sourceService).add(eq(projectId), eq(crId), eq(actor), captor.capture());
        assertThat(captor.getValue().channel()).isEqualTo("GMAIL_AUTO");
        verify(crService, never()).create(any(), any(), any(), any());
        verify(reviewService, never()).create(any(), any(), any(), any());
        assertThat(source.getExternalMessageId()).isEqualTo("m1");
        assertThat(result.reply()).isTrue();
        assertThat(result.reviewVersionId()).isEqualTo(reviewId);
        assertThat(result.progressStatus()).isEqualTo("IN_REVIEW");
    }

    @Test
    @DisplayName("회신 시 현재 검토 버전이 동결돼 있으면 항목을 복사한 새 초안을 만든다")
    void createsNewDraftWhenFrozen() {
        ChangeRequest cr = threadCr(projectId, review(true, "FROZEN"), "RECEIVED");
        savedSource(cr);
        when(sourceService.add(eq(projectId), eq(crId), eq(actor), any()))
                .thenReturn(new AddRequestSourceResponse(crId, sourceId, List.of(), now));
        UUID newReview = UUID.randomUUID();
        when(reviewService.create(projectId, crId, actor, new CreateReviewVersionRequest(reviewId)))
                .thenReturn(new CreateReviewVersionResponse(crId, newReview, 2, UUID.randomUUID(), "DRAFT", reviewId, 3, now));

        assertThat(facade.register(projectId, actor, mail("Re: 결제")).reviewVersionId()).isEqualTo(newReview);
    }

    @Test
    @DisplayName("스레드의 최신 CR이 완료(고객 회신 발송)됐으면 다시 열지 않고 새 CR을 만든다")
    void createsNewRequestAfterClosedThread() {
        threadCr(projectId, review(true, "FROZEN"), "CLOSED");
        stubCreate();
        savedSource(mock(ChangeRequest.class));

        assertThat(facade.register(projectId, actor, mail("Re: 견적 확인")).reply()).isFalse();
        verify(sourceService, never()).add(any(), any(), any(), any());
        verify(crService).create(eq(projectId), eq(actor), eq("RECEIVED"), any());
    }

    @Test
    @DisplayName("스레드 CR이 다른 프로젝트 소속이면 회신으로 보지 않고 새 CR을 만든다")
    void ignoresThreadInOtherProject() {
        threadCr(UUID.randomUUID(), review(false, "DRAFT"), "RECEIVED");
        stubCreate();
        savedSource(mock(ChangeRequest.class));

        assertThat(facade.register(projectId, actor, mail("요청")).reply()).isFalse();
        verify(sourceService, never()).add(any(), any(), any(), any());
    }

    @Test
    @DisplayName("회신 항목 저장: 이전 원문의 항목은 그대로 두고(변경 없음), 최신 원문의 기존 항목만 새 결과로 바꾼다")
    void appendsItemsKeepingOtherSources() {
        RequestSource older = mock(RequestSource.class);
        when(older.getRequestSourceId()).thenReturn(UUID.randomUUID());
        RequestSource latest = mock(RequestSource.class);
        when(latest.getRequestSourceId()).thenReturn(sourceId);
        RequestItem kept = item(older, "function", "feature_add", "영문 상세페이지 추가");
        RequestItem replaced = item(latest, "function", "feature_add", "이전 회신 분석 결과");
        when(itemRepo.findAllForReview(reviewId)).thenReturn(List.of(kept, replaced));
        SaveRequestItemsRequest.Item fresh = new SaveRequestItemsRequest.Item(null, "function", "언어 선택 전환",
                sourceId, 0, 10, List.of(), "feature_add");

        facade.appendRequestItems(projectId, crId, reviewId, actor, 7L, sourceId, "회신", List.of(fresh));

        ArgumentCaptor<SaveRequestItemsRequest> captor = ArgumentCaptor.forClass(SaveRequestItemsRequest.class);
        verify(itemService).save(eq(projectId), eq(crId), eq(reviewId), eq(actor), captor.capture());
        SaveRequestItemsRequest saved = captor.getValue();
        assertThat(saved.expectedItemRevision()).isEqualTo(7L);
        assertThat(saved.items()).hasSize(2);
        SaveRequestItemsRequest.Item first = saved.items().get(0);
        assertThat(first.requestItemId()).isEqualTo(kept.getRequestItemId());     // 기존 항목 유지
        assertThat(first.changeKind()).isEqualTo("feature_add");                 // 하위 분류도 그대로 (변경 없음 판정)
        assertThat(saved.items().get(1)).isEqualTo(fresh);
    }

    @Test
    @DisplayName("최신 원문이 외부 메일이고 앞선 원문이 있을 때만 회신으로 본다")
    void detectsExternalReply() {
        RequestSource manual = mock(RequestSource.class);
        RequestSource mailSource = mock(RequestSource.class);
        when(mailSource.getExternalMessageId()).thenReturn("m2");
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(manual, mailSource));
        assertThat(facade.isExternalReply(crId)).isTrue();

        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(mailSource));
        assertThat(facade.isExternalReply(crId)).isFalse();                      // 첫 메일은 회신 아님

        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(mailSource, manual));
        assertThat(facade.isExternalReply(crId)).isFalse();                      // 수동 추가 원문은 기존 동작
    }

    private RequestItem item(RequestSource source, String type, String kind, String content) {
        RequestItem item = mock(RequestItem.class);
        when(item.getRequestItemId()).thenReturn(UUID.randomUUID());
        when(item.getRequestSource()).thenReturn(source);
        when(item.getItemType()).thenReturn(type);
        when(item.getChangeKind()).thenReturn(kind);
        when(item.getContent()).thenReturn(content);
        return item;
    }

    private RequestSource source(String messageId, String text) {
        RequestSource s = mock(RequestSource.class);
        when(s.getRequestSourceId()).thenReturn(UUID.randomUUID());
        when(s.getExternalMessageId()).thenReturn(messageId);
        when(s.getRequestOriginalText()).thenReturn(text);
        when(s.getReceivedAt()).thenReturn(now);
        return s;
    }

    @Test
    @DisplayName("회신 맥락: 최신 원문을 뺀 이전 원문(최근 5통)과 Agent 1이 받는 유형의 현재 항목")
    void buildsThreadContext() {
        List<RequestSource> sources = new java.util.ArrayList<>();
        for (int n = 1; n <= 7; n++) {
            sources.add(source("m" + n, "메일" + n));
        }
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(sources);
        RequestItem function = item(sources.get(0), "function", "feature_add", "영문 상세페이지 추가");
        RequestItem other = item(sources.get(0), "memo", null, "메모 유형");
        RequestItem fromLatest = item(sources.get(6), "function", "feature_add", "이 회신의 이전 분석 결과");
        when(itemRepo.findAllForReview(reviewId)).thenReturn(List.of(function, other, fromLatest));

        var ctx = facade.getThreadContext(crId, reviewId).orElseThrow();

        assertThat(ctx.messages()).extracting(m -> m.messageId()).containsExactly("m2", "m3", "m4", "m5", "m6");
        assertThat(ctx.items()).extracting(i -> i.content()).containsExactly("영문 상세페이지 추가");
    }

    @Test
    @DisplayName("회신이 아니면(첫 메일·최신 원문이 수동) 맥락이 없다")
    void noThreadContextForFirstMail() {
        RequestSource first = source("m1", "첫 메일");
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(first));
        assertThat(facade.getThreadContext(crId, reviewId)).isEmpty();
        RequestSource manual = source(null, "수동");
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(first, manual));
        assertThat(facade.getThreadContext(crId, reviewId)).isEmpty();
    }

    @Test
    @DisplayName("회신 반영: UPDATE는 대상을 잇는 새 항목, RETRACT는 제외, NEW는 추가, 언급 없는 항목은 유지")
    void appliesThreadChanges() {
        RequestSource older = source("m1", "첫 메일");
        RequestItem english = item(older, "function", "feature_add", "영문 상세페이지 추가");
        RequestItem filter = item(older, "function", "feature_change", "검색 필터 적용");
        RequestItem manual = item(null, "constraint", null, "PM이 추가한 제약");
        when(itemRepo.findAllForReview(reviewId)).thenReturn(List.of(english, filter, manual));
        var updated = new SaveRequestItemsRequest.Item(null, "function", "영문 페이지는 언어 선택으로 전환", sourceId, 0, 5,
                List.of(), "feature_change");
        var added = new SaveRequestItemsRequest.Item(null, "function", "카카오 로그인 추가", sourceId, 6, 10, List.of(),
                "feature_add");
        var ignored = new SaveRequestItemsRequest.Item(null, "function", "없는 항목 철회", sourceId, null, null, List.of(), null);

        facade.applyThreadItems(projectId, crId, reviewId, actor, 4L, sourceId, "회신", List.of(
                new com.weave.changerequest.dto.ThreadItemChange(
                        com.weave.changerequest.dto.ThreadItemChange.Action.UPDATE, english.getRequestItemId(), updated),
                new com.weave.changerequest.dto.ThreadItemChange(
                        com.weave.changerequest.dto.ThreadItemChange.Action.RETRACT, filter.getRequestItemId(), updated),
                new com.weave.changerequest.dto.ThreadItemChange(
                        com.weave.changerequest.dto.ThreadItemChange.Action.NEW, null, added),
                new com.weave.changerequest.dto.ThreadItemChange(
                        com.weave.changerequest.dto.ThreadItemChange.Action.RETRACT, UUID.randomUUID(), ignored)));

        ArgumentCaptor<SaveRequestItemsRequest> captor = ArgumentCaptor.forClass(SaveRequestItemsRequest.class);
        verify(itemService).save(eq(projectId), eq(crId), eq(reviewId), eq(actor), captor.capture());
        List<SaveRequestItemsRequest.Item> saved = captor.getValue().items();
        assertThat(saved).extracting(SaveRequestItemsRequest.Item::content)
                .containsExactly("PM이 추가한 제약", "영문 페이지는 언어 선택으로 전환", "카카오 로그인 추가");
        assertThat(saved.get(0).requestItemId()).isEqualTo(manual.getRequestItemId());     // 수동 항목 유지
        assertThat(saved.get(1).requestItemId()).isNull();                                 // 수정 = 대상을 잇는 새 항목
        assertThat(saved.get(1).predecessorItemIds()).containsExactly(english.getRequestItemId());
        assertThat(saved.get(1).requestSourceId()).isEqualTo(sourceId);                    // 근거는 회신 원문
        assertThat(saved.get(2).requestItemId()).isNull();                                 // 새 항목
        assertThat(saved.get(2).predecessorItemIds()).isEmpty();
    }

    @Test
    @DisplayName("회신 맥락의 이전 메일은 요약이 있으면 요약, 없으면 원문을 쓴다")
    void threadContextPrefersSummary() {
        RequestSource summarized = source("m1", "아주 긴 첫 메일 원문 …");
        when(summarized.getSummary()).thenReturn("검색 필터와 영문 상세페이지 추가 요청.");
        RequestSource plain = source("m2", "두 번째 메일 원문");
        RequestSource latest = source("m3", "이번 회신");
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(summarized, plain, latest));

        var ctx = facade.getThreadContext(crId, reviewId).orElseThrow();

        assertThat(ctx.messages()).extracting(m -> m.text())
                .containsExactly("검색 필터와 영문 상세페이지 추가 요청.", "두 번째 메일 원문");
    }

    /** 최신 원문의 이전 분석이 기존 항목을 수정한 결과 (predecessor 하나) */
    private RequestItem updatedFrom(RequestSource latest, RequestItem predecessor, String content) {
        UUID predecessorId = predecessor.getRequestItemId();
        RequestItem item = item(latest, "function", "feature_change", content);
        List<UUID> parents = List.of(predecessorId);
        when(item.getPredecessorItemIds()).thenReturn(parents);
        when(itemRepo.findById(predecessorId)).thenReturn(Optional.of(predecessor));
        return item;
    }

    @Test
    @DisplayName("회신 재분석: 이전 분석이 수정한 항목은 수정 전 내용으로 맥락에 넣는다 (원래 항목이 사라지지 않음)")
    void reanalysisContextRestoresUpdatedItem() {
        RequestSource older = source("m1", "첫 메일");
        RequestSource latest = source("m2", "이번 회신");
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(older, latest));
        RequestItem english = item(older, "function", "feature_add", "영문 상세페이지 추가 — 상품명·설명 영어 표시");
        RequestItem updated = updatedFrom(latest, english, "영문 상세페이지 — 언어 선택 전환");
        RequestItem fresh = item(latest, "question", null, "이 회신에서 새로 나온 질문");
        when(itemRepo.findAllForReview(reviewId)).thenReturn(List.of(updated, fresh));   // english는 이미 retire

        var ctx = facade.getThreadContext(crId, reviewId).orElseThrow();

        assertThat(ctx.items()).hasSize(1);
        assertThat(ctx.items().get(0).requestItemId()).isEqualTo(updated.getRequestItemId()); // 현재 항목 ID로 지정
        assertThat(ctx.items().get(0).content()).isEqualTo("영문 상세페이지 추가 — 상품명·설명 영어 표시");
    }

    @Test
    @DisplayName("회신 재분석 반영: 언급 없으면 수정 전 내용으로 되돌리고, 다시 UPDATE하면 현재 항목을 잇는다")
    void reanalysisApplyRestoresOrUpdates() {
        RequestSource older = source("m1", "첫 메일");
        RequestSource latest = mock(RequestSource.class);
        when(latest.getRequestSourceId()).thenReturn(sourceId);
        RequestItem english = item(older, "function", "feature_add", "영문 상세페이지 추가");
        RequestItem updated = updatedFrom(latest, english, "영문 상세페이지 — 언어 선택 전환");
        when(itemRepo.findAllForReview(reviewId)).thenReturn(List.of(updated));

        // 1) 이번 분석이 해당 항목을 언급하지 않음 → 수정 전 내용·근거 원문으로 되돌린다
        facade.applyThreadItems(projectId, crId, reviewId, actor, 3L, sourceId, "회신", List.of());
        ArgumentCaptor<SaveRequestItemsRequest> captor = ArgumentCaptor.forClass(SaveRequestItemsRequest.class);
        verify(itemService).save(eq(projectId), eq(crId), eq(reviewId), eq(actor), captor.capture());
        SaveRequestItemsRequest.Item restored = captor.getValue().items().get(0);
        assertThat(restored.requestItemId()).isEqualTo(updated.getRequestItemId());
        assertThat(restored.content()).isEqualTo("영문 상세페이지 추가");
        assertThat(restored.requestSourceId()).isEqualTo(older.getRequestSourceId());
        assertThat(restored.changeKind()).isEqualTo("feature_add");

        // 2) 다시 UPDATE → 현재 항목을 잇는 새 항목
        var again = new SaveRequestItemsRequest.Item(null, "function", "영문 상세페이지 — 상품명·설명 영어, 언어 선택 전환",
                sourceId, 0, 5, List.of(), "feature_add");
        facade.applyThreadItems(projectId, crId, reviewId, actor, 4L, sourceId, "회신", List.of(
                new com.weave.changerequest.dto.ThreadItemChange(
                        com.weave.changerequest.dto.ThreadItemChange.Action.UPDATE, updated.getRequestItemId(), again)));
        verify(itemService, org.mockito.Mockito.times(2)).save(eq(projectId), eq(crId), eq(reviewId), eq(actor),
                captor.capture());
        List<SaveRequestItemsRequest.Item> saved = captor.getValue().items();
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).requestItemId()).isNull();
        assertThat(saved.get(0).predecessorItemIds()).containsExactly(updated.getRequestItemId());
    }

    @Test
    @DisplayName("같은 회신을 여러 번 재분석해도 회신 분석 전의 원래 항목까지 거슬러 올라간다")
    void reanalysisFollowsPredecessorChain() {
        RequestSource older = source("m1", "첫 메일");
        RequestSource latest = source("m2", "이번 회신");
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(older, latest));
        RequestItem english = item(older, "function", "feature_add", "원래 항목");
        RequestItem first = updatedFrom(latest, english, "1차 수정");
        RequestItem second = updatedFrom(latest, first, "2차 수정");
        when(itemRepo.findAllForReview(reviewId)).thenReturn(List.of(second));

        var ctx = facade.getThreadContext(crId, reviewId).orElseThrow();

        assertThat(ctx.items()).extracting(i -> i.content()).containsExactly("원래 항목");
        assertThat(ctx.items().get(0).requestItemId()).isEqualTo(second.getRequestItemId());
    }

    @Test
    @DisplayName("문서함에 저장한 첨부파일을 원문 첨부로 연결한다")
    void linksAttachments() {
        stubCreate();
        RequestSource source = savedSource(mock(ChangeRequest.class));
        UUID file = UUID.randomUUID();
        ExternalMailSource withFile = new ExternalMailSource("GMAIL_AUTO", "m1", "t1", "요청", "결제 기능을 추가해 주세요.",
                "Client <client@example.com>", "pm@weave.io", now, List.of(file));

        facade.register(projectId, actor, withFile);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<RequestAttachment>> captor = ArgumentCaptor.forClass(List.class);
        verify(attachmentRepo).saveAll(captor.capture());
        assertThat(captor.getValue()).singleElement().satisfies(a -> {
            assertThat(a.getFileObjectId()).isEqualTo(file);
            assertThat(a.getRequestSource()).isSameAs(source);
        });
    }

    @Test
    @DisplayName("첨부가 없으면 원문 첨부를 만들지 않는다")
    void noAttachments() {
        stubCreate();
        savedSource(mock(ChangeRequest.class));

        facade.register(projectId, actor, mail("요청"));

        verify(attachmentRepo, never()).saveAll(any());
    }

    private ChangeRequest crWithStatus(String status) {
        ChangeRequest cr = ChangeRequest.create(projectId, null, "CR-1", "제목", "NORMAL", status, now, actor);
        when(crRepo.findActiveById(crId)).thenReturn(Optional.of(cr));
        return cr;
    }

    @Test
    void 답장이_필요없는_메일은_DISMISSED로_바꾸고_분류_결과를_남긴다() {
        ChangeRequest cr = crWithStatus("RECEIVED");

        assertThat(facade.applyIntake(crId, "ACKNOWLEDGEMENT", 0.9, "확인 회신", false)).isEqualTo("DISMISSED");
        assertThat(cr.getIntakeIntent()).isEqualTo("ACKNOWLEDGEMENT");
        assertThat(cr.getIntakeReason()).isEqualTo("확인 회신");
        assertThat(cr.isIntakeReviewRequired()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"INQUIRY", "SCHEDULE"})
    void 문의와_일정_조율은_답장_대상이라_DISMISSED하지_않는다(String intent) {
        crWithStatus("RECEIVED");

        assertThat(facade.applyIntake(crId, intent, 0.9, "답장 필요", false)).isEqualTo("RECEIVED");
    }

    @Test
    void 제외된_CR에_문의_회신이_오면_초기_상태로_복원한다() {
        crWithStatus("DISMISSED");

        assertThat(facade.applyIntake(crId, "INQUIRY", 0.9, "범위 문의", false)).isEqualTo("RECEIVED");
    }

    @Test
    void 분류_확신이_낮으면_상태를_바꾸지_않고_검토_필요로_둔다() {
        ChangeRequest cr = crWithStatus("RECEIVED");

        assertThat(facade.applyIntake(crId, "OTHER", 0.4, "애매함", true)).isEqualTo("RECEIVED");
        assertThat(cr.isIntakeReviewRequired()).isTrue();
    }

    @Test
    void 분류_실패도_검토_필요로_본다() {
        ChangeRequest cr = crWithStatus("RECEIVED");

        assertThat(facade.applyIntake(crId, null, null, "분류 실패", false)).isEqualTo("RECEIVED");
        assertThat(cr.isIntakeReviewRequired()).isTrue();
    }

    @Test
    void 제외된_CR이_변경요청으로_분류되면_초기_상태로_복원한다() {
        crWithStatus("DISMISSED");

        assertThat(facade.applyIntake(crId, "CHANGE_REQUEST", 0.95, "기능 추가", false)).isEqualTo("RECEIVED");
    }

    @Test
    void 이전_메일_요약은_최신_원문을_빼고_요약이_없으면_원문을_쓴다() {
        ChangeRequest cr = ChangeRequest.create(projectId, null, "CR-1", "제목", "NORMAL", "RECEIVED", now, actor);
        RequestSource first = RequestSource.create(cr, "첫 메일 원문", null, null, "GMAIL_AUTO", now, "h1", now, actor);
        RequestSource second = RequestSource.create(cr, "둘째 메일 원문", null, null, "GMAIL_AUTO", now, "h2", now, actor);
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(first, second));

        assertThat(facade.getThreadSummary(crId)).isEqualTo("첫 메일 원문");
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(first));
        assertThat(facade.getThreadSummary(crId)).isNull();
    }

    @Test
    @DisplayName("신규 알림 표시: 항목을 철회만 한 회신도 남기고, 항목 변화가 없는 회신(인사 등)은 남기지 않는다")
    void marksSourceWhenReplyChangesItems() {
        RequestSource older = mock(RequestSource.class);
        when(older.getRequestSourceId()).thenReturn(UUID.randomUUID());
        RequestItem filter = item(older, "function", "feature_change", "검색 필터 적용");
        when(itemRepo.findAllForReview(reviewId)).thenReturn(List.of(filter));
        var none = new SaveRequestItemsRequest.Item(null, "function", "철회", sourceId, null, null, List.of(), null);

        facade.applyThreadItems(projectId, crId, reviewId, actor, 1L, sourceId, "회신", List.of());
        facade.applyThreadItems(projectId, crId, reviewId, actor, 2L, sourceId, "회신", List.of(
                new com.weave.changerequest.dto.ThreadItemChange(
                        com.weave.changerequest.dto.ThreadItemChange.Action.RETRACT, UUID.randomUUID(), none)));
        facade.appendRequestItems(projectId, crId, reviewId, actor, 3L, sourceId, "회신", List.of());
        verify(sourceRepo, org.mockito.Mockito.never()).markItemChanged(sourceId);

        facade.applyThreadItems(projectId, crId, reviewId, actor, 4L, sourceId, "회신", List.of(
                new com.weave.changerequest.dto.ThreadItemChange(
                        com.weave.changerequest.dto.ThreadItemChange.Action.RETRACT, filter.getRequestItemId(), none)));
        verify(sourceRepo).markItemChanged(sourceId);
    }

    // ── 완료 후 고객 회신으로 만든 새 요청의 이전 요청 맥락 (#163) ──

    private ChangeRequest requestOf(UUID id, UUID project, String status) {
        ChangeRequest cr = mock(ChangeRequest.class);
        when(cr.getChangeRequestId()).thenReturn(id);
        when(cr.getProjectId()).thenReturn(project);
        when(cr.getProgressStatus()).thenReturn(status);
        return cr;
    }

    private RequestSource sourceOf(ChangeRequest cr, String threadId, String messageId, String summary, String text) {
        RequestSource source = mock(RequestSource.class);
        when(source.getChangeRequest()).thenReturn(cr);
        when(source.getExternalThreadId()).thenReturn(threadId);
        when(source.getExternalMessageId()).thenReturn(messageId);
        when(source.getRequestSourceId()).thenReturn(UUID.randomUUID());
        when(source.getReceivedAt()).thenReturn(now);
        when(source.getSummary()).thenReturn(summary);
        when(source.getRequestOriginalText()).thenReturn(text);
        return source;
    }

    @Test
    @DisplayName("새 요청이면 같은 스레드의 최근 완료 요청과 그 고객 메일(요약 우선)을 돌려준다")
    void previousRequestContextFindsClosedRequestInThread() {
        UUID previousId = UUID.randomUUID();
        UUID olderId = UUID.randomUUID();
        ChangeRequest current = requestOf(crId, projectId, "RECEIVED");
        ChangeRequest previous = requestOf(previousId, projectId, "CLOSED");
        ChangeRequest older = requestOf(olderId, projectId, "CLOSED");
        RequestSource own = sourceOf(current, "t1", "m3", null, "견적에서 B 기능은 빼 주세요");
        RequestSource prevFirst = sourceOf(previous, "t1", "m1", "결제 기능 추가 요청", "원문1");
        RequestSource prevSecond = sourceOf(previous, "t1", "m2", null, "결제 수단은 카드만");
        RequestSource olderSource = sourceOf(older, "t1", "m0", "오래된 요청", "원문0");
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(own));
        when(sourceRepo.findAllByExternalThreadIdAndChangeRequestDeletedAtIsNullOrderByCreatedAtDesc("t1"))
                .thenReturn(List.of(own, prevSecond, prevFirst, olderSource));
        when(sourceRepo.findAllByChangeRequestId(previousId)).thenReturn(List.of(prevFirst, prevSecond));

        var context = facade.getPreviousRequestContext(crId).orElseThrow();

        assertThat(context.changeRequestId()).isEqualTo(previousId);
        assertThat(context.customerMessages()).extracting(m -> m.text())
                .containsExactly("결제 기능 추가 요청", "결제 수단은 카드만");
        assertThat(context.customerMessages()).extracting(m -> m.messageId()).containsExactly("m1", "m2");
    }

    @Test
    @DisplayName("원문이 둘 이상(같은 요청 안의 회신)이거나 스레드 없이 수집된 요청이면 이전 요청 맥락이 없다")
    void previousRequestContextEmptyForReplyOrManual() {
        ChangeRequest current = requestOf(crId, projectId, "RECEIVED");
        RequestSource first = sourceOf(current, "t1", "m1", null, "a");
        RequestSource second = sourceOf(current, "t1", "m2", null, "b");
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(first, second));
        assertThat(facade.getPreviousRequestContext(crId)).isEmpty();

        RequestSource manual = sourceOf(current, null, null, null, "수동 등록");
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(manual));
        assertThat(facade.getPreviousRequestContext(crId)).isEmpty();
    }

    @Test
    @DisplayName("스레드에 완료 요청이 없거나 다른 프로젝트 요청뿐이면 이전 요청 맥락이 없다")
    void previousRequestContextIgnoresOpenOrOtherProject() {
        ChangeRequest current = requestOf(crId, projectId, "RECEIVED");
        ChangeRequest open = requestOf(UUID.randomUUID(), projectId, "IN_REVIEW");
        ChangeRequest otherProject = requestOf(UUID.randomUUID(), UUID.randomUUID(), "CLOSED");
        RequestSource own = sourceOf(current, "t1", "m3", null, "새 메일");
        when(sourceRepo.findAllByChangeRequestId(crId)).thenReturn(List.of(own));
        RequestSource openSource = sourceOf(open, "t1", "m2", null, "x");
        RequestSource otherSource = sourceOf(otherProject, "t1", "m1", null, "y");
        when(sourceRepo.findAllByExternalThreadIdAndChangeRequestDeletedAtIsNullOrderByCreatedAtDesc("t1"))
                .thenReturn(List.of(own, openSource, otherSource));

        assertThat(facade.getPreviousRequestContext(crId)).isEmpty();
    }
}
