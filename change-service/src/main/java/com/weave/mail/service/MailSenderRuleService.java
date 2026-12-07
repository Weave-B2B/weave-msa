package com.weave.mail.service;

import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.mail.dto.SenderRuleRequest;
import com.weave.mail.dto.SenderRuleView;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.entity.MailSenderRule;
import com.weave.mail.exception.MailErrorCode;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.repository.MailSenderRuleRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 내 Gmail 연결의 수집 대상 발신자 관리. 대상 프로젝트에 변경 요청 등록 권한이 있어야 한다 */
@Service
@RequiredArgsConstructor
public class MailSenderRuleService {

    private final MailConnectionRepository connectionRepository;
    private final MailSenderRuleRepository ruleRepository;
    private final ChangeIdentityGateway identityGateway;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<SenderRuleView> list(UUID memberId) {
        return ruleRepository.findAllByMailConnection_MailConnectionIdOrderByCreatedAtAsc(
                        connection(memberId).getMailConnectionId())
                .stream().map(SenderRuleView::from).toList();
    }

    /**
     * 같은 발신자가 이미 있으면 새 규칙을 만들지 않는다 (발신자 1명 → 프로젝트 1개).
     * 같은 프로젝트면 다시 켜고, 다른 프로젝트면 수집을 중지한 규칙만 그 프로젝트로 옮긴다.
     * 수집 중인 규칙은 메일이 두 프로젝트로 나뉘지 않도록 먼저 중지해야 한다.
     */
    @Transactional
    public SenderRuleView add(UUID memberId, SenderRuleRequest request) {
        identityGateway.assertChangeRequestPermission(memberId, request.projectId(), ChangeRequestAction.CREATE);
        MailConnection connection = connection(memberId);
        String sender = MailConnection.normalize(request.senderEmail());
        var existing = ruleRepository.findAllByMailConnection_MailConnectionIdOrderByCreatedAtAsc(
                        connection.getMailConnectionId()).stream()
                .filter(r -> r.getSenderEmail().equals(sender)).findFirst();
        if (existing.isPresent()) {
            MailSenderRule rule = existing.get();
            if (rule.getProjectId().equals(request.projectId())) {
                rule.enable();
            } else if (Boolean.TRUE.equals(rule.getEnabled())) {
                throw new BusinessException(GlobalErrorCode.CONFLICT,
                        "이 발신자는 다른 프로젝트에서 수집 중입니다. 기존 프로젝트에서 수집을 중지한 뒤 다시 등록해 주세요.");
            } else {
                rule.reassign(request.projectId());
            }
            return SenderRuleView.from(existing.get());
        }
        return SenderRuleView.from(ruleRepository.save(
                MailSenderRule.create(connection, request.projectId(), sender, memberId, OffsetDateTime.now(clock))));
    }

    @Transactional
    public void disable(UUID memberId, UUID ruleId) {
        MailSenderRule rule = ruleRepository.findById(ruleId)
                .filter(r -> r.getMailConnection().getCompanyMemberId().equals(memberId))
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        rule.disable();
    }

    private MailConnection connection(UUID memberId) {
        if (memberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        return connectionRepository.findByCompanyMemberId(memberId)
                .orElseThrow(() -> new BusinessException(MailErrorCode.CONNECTION_NOT_FOUND));
    }
}
