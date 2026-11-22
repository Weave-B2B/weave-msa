package com.weave.mail.repository;

import com.weave.mail.entity.MailSenderRule;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MailSenderRuleRepository extends JpaRepository<MailSenderRule, UUID> {

    /** 수집 판정: 이 연결에서 이 발신자가 수집 대상인지 (발신자는 소문자로 넘긴다) */
    Optional<MailSenderRule> findByMailConnection_MailConnectionIdAndSenderEmailAndEnabledTrue(
            UUID mailConnectionId, String senderEmail);

    List<MailSenderRule> findAllByMailConnection_MailConnectionIdOrderByCreatedAtAsc(UUID mailConnectionId);

    List<MailSenderRule> findAllByProjectIdOrderByCreatedAtAsc(UUID projectId);
}
