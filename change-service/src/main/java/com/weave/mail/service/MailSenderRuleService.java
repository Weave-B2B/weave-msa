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

    /** 같은 발신자가 이미 있으면 프로젝트를 바꾸지 않고 다시 켠다 (발신자 1명 → 프로젝트 1개) */
    @Transactional
    public SenderRuleView add(UUID memberId, SenderRuleRequest request) {
        identityGateway.assertChangeRequestPermission(memberId, request.projectId(), ChangeRequestAction.CREATE);
        MailConnection connection = connection(memberId);
        String sender = MailConnection.normalize(request.senderEmail());
        var existing = ruleRepository.findAllByMailConnection_MailConnectionIdOrderByCreatedAtAsc(
                        connection.getMailConnectionId()).stream()
                .filter(r -> r.getSenderEmail().equals(sender)).findFirst();
        if (existing.isPresent()) {
            if (!existing.get().getProjectId().equals(request.projectId())) {
                throw new BusinessException(GlobalErrorCode.CONFLICT, "이 발신자는 다른 프로젝트에 등록되어 있습니다.");
            }
            existing.get().enable();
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
