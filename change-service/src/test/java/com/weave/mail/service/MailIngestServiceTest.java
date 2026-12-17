package com.weave.mail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.api.services.gmail.model.Message;
import com.weave.changerequest.dto.ExternalMailIntakeResult;
import com.weave.changerequest.dto.ExternalMailSource;
import com.weave.changerequest.facade.ExternalMailIntakeFacade;
import com.weave.common.ai.facade.Agent1Facade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.mail.client.GmailApiClient;
import com.weave.mail.client.MailIntentClient;
import com.weave.mail.dto.MailIntent;
import com.weave.mail.dto.ParsedMail;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.entity.MailSenderRule;
import com.weave.mail.integration.MailAttachmentStore;
import com.weave.mail.repository.MailSenderRuleRepository;
import com.weave.mail.service.MailIngestService.Outcome;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MailIngestServiceTest {

    private final GmailApiClient gmail = mock(GmailApiClient.class);
    private final MailMessageParser parser = mock(MailMessageParser.class);
    private final MailSenderRuleRepository rules = mock(MailSenderRuleRepository.class);
    private final ExternalMailIntakeFacade intake = mock(ExternalMailIntakeFacade.class);
    private final Agent1Facade agent1 = mock(Agent1Facade.class);
    private final MailAttachmentStore attachmentStore = mock(MailAttachmentStore.class);
    private final MailIntentClient intentClient = mock(MailIntentClient.class);
    private final CompanyMailPolicy policies = mock(CompanyMailPolicy.class);
    private final CompanyMailPolicy.Decision policy = new CompanyMailPolicy.Decision(
            UUID.randomUUID(), CompanyMailPolicy.Mode.ALLOW, 1);
    private final MailIngestService service = new MailIngestService(gmail, parser, rules, intake, agent1, attachmentStore,
            intentClient, policies);

    private final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
    private final UUID memberId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID crId = UUID.randomUUID();
    private final UUID reviewId = UUID.randomUUID();
    private MailConnection connection;

    @BeforeEach
    void setUp() {
        when(policies.resolve(projectId, memberId)).thenReturn(policy);
        connection = MailConnection.connect(memberId, "pm@weave.io", "enc", now);
        when(gmail.getMessage("rt", "m1")).thenReturn(new Message().setId("m1"));
        when(parser.parse(any())).thenReturn(new ParsedMail("m1", "t1", "client@example.com",
                "Client <client@example.com>", "pm@weave.io", "결제 요청", now, "카드 결제 추가", List.of()));
        when(intake.register(any(), any(), any())).thenReturn(
                new ExternalMailIntakeResult(projectId, crId, UUID.randomUUID(), reviewId, false, "RECEIVED"));
        when(intentClient.classify(any(), any(), eq(projectId), eq(policy)))
                .thenReturn(new MailIntent("CHANGE_REQUEST", 0.95, "기능 추가 요청", false, "MASKED"));
        when(intake.applyIntake(any(), any(), any(), any(), anyBoolean(), any())).thenReturn("RECEIVED");
    }

    private void allowSender() {
        when(rules.findByMailConnection_MailConnectionIdAndSenderEmailAndEnabledTrue(any(), eq("client@example.com")))
                .thenReturn(Optional.of(MailSenderRule.create(connection, projectId, "client@example.com", memberId, now)));
    }

    @Test
    void 이미_수집한_메시지는_Gmail을_다시_부르지_않는다() {
        when(intake.isAlreadyCollected("m1")).thenReturn(true);

        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.DUPLICATE);
        verify(gmail, never()).getMessage(any(), any());
    }

    @Test
    void 규칙에_없는_발신자는_저장하지_않는다() {
        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.SENDER_NOT_ALLOWED);
        verify(intake, never()).register(any(), any(), any());
    }

    @Test
    void 허용된_발신자는_GMAIL_AUTO_원문으로_등록하고_연결한_구성원으로_분해를_요청한다() {
        allowSender();

        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.COLLECTED);

        ArgumentCaptor<ExternalMailSource> captor = ArgumentCaptor.forClass(ExternalMailSource.class);
        verify(intake).register(eq(projectId), eq(memberId), captor.capture());
        assertThat(captor.getValue().channel()).isEqualTo("GMAIL_AUTO");
        assertThat(captor.getValue().messageId()).isEqualTo("m1");
        assertThat(captor.getValue().threadId()).isEqualTo("t1");
        verify(agent1).requestDecomposition(projectId, crId, reviewId, memberId);
    }

    @Test
    void 분해가_진행_중이면_원문은_남기고_재분석_필요로_표시한다() {
        allowSender();
        when(agent1.requestDecomposition(any(), any(), any(), any()))
                .thenThrow(new BusinessException(GlobalErrorCode.CONFLICT));

        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.COLLECTED);
        verify(intake).markNeedsReanalysis(crId);
    }

    @Test
    void 프로젝트_기준선이_없으면_원문만_저장하고_분해는_보류한다() {
        allowSender();
        when(intake.register(any(), any(), any())).thenReturn(
                new ExternalMailIntakeResult(projectId, crId, UUID.randomUUID(), null, false, "RECEIVED"));

        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.COLLECTED_NO_BASELINE);
        verify(intake).markNeedsReanalysis(crId);
        verify(agent1, never()).requestDecomposition(any(), any(), any(), any());
    }

    @Test
    void 첨부파일은_문서함에_저장해_원문에_연결하고_실패한_파일은_건너뛴다() {
        allowSender();
        when(parser.parse(any())).thenReturn(new ParsedMail("m1", "t1", "client@example.com",
                "Client <client@example.com>", "pm@weave.io", "결제 요청", now, "카드 결제 추가", List.of(
                        new ParsedMail.Attachment("요청.pdf", "application/pdf", "a1", null, 3),
                        new ParsedMail.Attachment("메모.txt", "text/plain", null, "aGk", 2),
                        new ParsedMail.Attachment("깨진.zip", "application/zip", "a3", null, 3))));
        UUID pdf = UUID.randomUUID();
        UUID memo = UUID.randomUUID();
        when(gmail.getAttachment("rt", "m1", "a1")).thenReturn(new byte[] {1, 2, 3});
        when(gmail.getAttachment("rt", "m1", "a3")).thenThrow(new IllegalStateException("gmail"));
        when(attachmentStore.store(projectId, memberId, "요청.pdf", "application/pdf", new byte[] {1, 2, 3})).thenReturn(pdf);
        when(attachmentStore.store(projectId, memberId, "메모.txt", "text/plain", "hi".getBytes())).thenReturn(memo);

        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.COLLECTED);

        ArgumentCaptor<ExternalMailSource> captor = ArgumentCaptor.forClass(ExternalMailSource.class);
        verify(intake).register(eq(projectId), eq(memberId), captor.capture());
        assertThat(captor.getValue().attachmentFileObjectIds()).containsExactly(pdf, memo);
    }

    @Test
    void 규칙에_없는_발신자의_첨부는_저장하지_않는다() {
        when(parser.parse(any())).thenReturn(new ParsedMail("m1", "t1", "client@example.com",
                "Client <client@example.com>", "pm@weave.io", "결제 요청", now, "카드 결제 추가",
                List.of(new ParsedMail.Attachment("요청.pdf", "application/pdf", "a1", null, 3))));

        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.SENDER_NOT_ALLOWED);
        verify(gmail, never()).getAttachment(any(), any(), any());
        verify(attachmentStore, never()).store(any(), any(), any(), any(), any());
    }

    @Test
    void 새_메일은_의도_분류_결과를_CR에_기록한다() {
        allowSender();

        service.ingest(connection, "rt", "m1");

        verify(intentClient).classify("결제 요청", "카드 결제 추가", projectId, policy);
        verify(intake).applyIntake(crId, "CHANGE_REQUEST", 0.95, "기능 추가 요청", false, "MASKED");
    }

    @Test
    void 변경요청이_아니면_DISMISSED로_두고_분해하지_않는다() {
        allowSender();
        when(intentClient.classify(any(), any(), eq(projectId), eq(policy)))
                .thenReturn(new MailIntent("ACKNOWLEDGEMENT", 0.9, "확인 회신", false));
        when(intake.applyIntake(any(), any(), any(), any(), anyBoolean(), any())).thenReturn("DISMISSED");

        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.DISMISSED);
        verify(agent1, never()).requestDecomposition(any(), any(), any(), any());
    }

    @Test
    void 분류_확신이_낮거나_실패하면_검토_필요로_두고_분해하지_않는다() {
        allowSender();
        when(intentClient.classify(any(), any(), eq(projectId), eq(policy))).thenReturn(MailIntent.failed("분류 실패"));

        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.REVIEW_REQUIRED);
        verify(intake).applyIntake(crId, null, null, "분류 실패", true, null);
        verify(agent1, never()).requestDecomposition(any(), any(), any(), any());
    }

    @Test
    void 자동_발송_메일은_모델을_부르지_않고_제외한다() {
        allowSender();
        when(parser.parse(any())).thenReturn(new ParsedMail("m1", "t1", "client@example.com",
                "Client <client@example.com>", "pm@weave.io", "알림", now, "자동 알림", List.of(), true));
        when(intake.applyIntake(any(), any(), any(), any(), anyBoolean(), any())).thenReturn("DISMISSED");

        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.DISMISSED);
        verify(intentClient, never()).classify(any(), any(), any(), any());
        verify(intake).applyIntake(crId, "OTHER", 1.0, "자동 발송 메일", false, null);
    }

    @Test
    void 진행_중_CR의_회신도_정책_검사_후_분해한다() {
        allowSender();
        when(intake.register(any(), any(), any())).thenReturn(
                new ExternalMailIntakeResult(projectId, crId, UUID.randomUUID(), reviewId, true, "RECEIVED"));

        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.COLLECTED);
        verify(intentClient).classify(any(), any(), eq(projectId), eq(policy));
        verify(agent1).requestDecomposition(projectId, crId, reviewId, memberId);
    }

    @Test
    void 제외된_CR의_회신은_현재_본문만_다시_분류한다() {
        allowSender();
        when(intake.register(any(), any(), any())).thenReturn(
                new ExternalMailIntakeResult(projectId, crId, UUID.randomUUID(), reviewId, true, "DISMISSED"));
        when(intake.isDismissed(crId)).thenReturn(true);


        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.COLLECTED);
        verify(intentClient).classify("결제 요청", "카드 결제 추가", projectId, policy);
        verify(agent1).requestDecomposition(projectId, crId, reviewId, memberId);
    }

    @Test
    void blockedCompanyStopsReplyBeforeAnyAiCall() {
        allowSender();
        when(intake.register(any(), any(), any())).thenReturn(
                new ExternalMailIntakeResult(projectId, crId, UUID.randomUUID(), reviewId, true, "RECEIVED"));
        when(policies.resolve(projectId, memberId)).thenReturn(
                new CompanyMailPolicy.Decision(policy.companyId(), CompanyMailPolicy.Mode.BLOCK, 2));
        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.REVIEW_REQUIRED);
        verify(intentClient, never()).classify(any(), any(), any(), any());
        verify(agent1, never()).requestDecomposition(any(), any(), any(), any());
    }

    @Test
    void policyFailureStopsNewMail() {
        allowSender();
        when(policies.resolve(projectId, memberId)).thenThrow(new IllegalStateException());
        assertThat(service.ingest(connection, "rt", "m1")).isEqualTo(Outcome.REVIEW_REQUIRED);
        verify(intentClient, never()).classify(any(), any(), any(), any());
        verify(agent1, never()).requestDecomposition(any(), any(), any(), any());
    }
}
