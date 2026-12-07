package com.weave.mail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.mail.dto.SenderRuleRequest;
import com.weave.mail.dto.SenderRuleView;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.entity.MailSenderRule;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.repository.MailSenderRuleRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MailSenderRuleServiceTest {

    private final MailConnectionRepository connections = mock(MailConnectionRepository.class);
    private final MailSenderRuleRepository rules = mock(MailSenderRuleRepository.class);
    private final ChangeIdentityGateway identity = mock(ChangeIdentityGateway.class);
    private final OffsetDateTime now = OffsetDateTime.parse("2026-12-07T09:00:00Z");
    private final MailSenderRuleService service = new MailSenderRuleService(
            connections, rules, identity, Clock.fixed(now.toInstant(), ZoneOffset.UTC));

    private final UUID me = UUID.randomUUID();
    private final UUID oldProject = UUID.randomUUID();
    private final UUID newProject = UUID.randomUUID();
    private final MailConnection connection = MailConnection.connect(me, "pm@weave.io", "enc", now);
    private MailSenderRule rule;

    @BeforeEach
    void setUp() {
        rule = MailSenderRule.create(connection, oldProject, "Customer@Moa.test", me, now);
        when(connections.findByCompanyMemberId(me)).thenReturn(Optional.of(connection));
        when(rules.findAllByMailConnection_MailConnectionIdOrderByCreatedAtAsc(any())).thenReturn(List.of(rule));
        when(rules.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void 수집을_중지한_발신자는_다른_프로젝트로_옮겨_다시_켠다() {
        rule.disable();

        SenderRuleView view = service.add(me, new SenderRuleRequest(newProject, "customer@moa.test"));

        assertThat(rule.getProjectId()).isEqualTo(newProject);
        assertThat(rule.getEnabled()).isTrue();
        assertThat(view.projectId()).isEqualTo(newProject);
        verify(rules, never()).save(any());
    }

    @Test
    void 수집_중인_발신자는_다른_프로젝트로_옮기지_않고_먼저_중지하라고_거절한다() {
        assertThatThrownBy(() -> service.add(me, new SenderRuleRequest(newProject, "customer@moa.test")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("수집을 중지한 뒤")
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(GlobalErrorCode.CONFLICT);
        assertThat(rule.getProjectId()).isEqualTo(oldProject);
        assertThat(rule.getEnabled()).isTrue();
    }

    @Test
    void 같은_프로젝트로_다시_추가하면_중지한_규칙을_다시_켠다() {
        rule.disable();

        service.add(me, new SenderRuleRequest(oldProject, "customer@moa.test"));

        assertThat(rule.getProjectId()).isEqualTo(oldProject);
        assertThat(rule.getEnabled()).isTrue();
    }

    @Test
    void 요청_등록_권한이_없는_프로젝트로는_옮기지_않는다() {
        rule.disable();
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN))
                .when(identity).assertChangeRequestPermission(me, newProject, ChangeRequestAction.CREATE);

        assertThatThrownBy(() -> service.add(me, new SenderRuleRequest(newProject, "customer@moa.test")))
                .isInstanceOf(BusinessException.class);
        assertThat(rule.getProjectId()).isEqualTo(oldProject);
        assertThat(rule.getEnabled()).isFalse();
    }
}
