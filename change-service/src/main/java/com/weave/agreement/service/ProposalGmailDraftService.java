package com.weave.agreement.service;

import com.weave.agreement.service.ProposalPdfService.DocumentKind;
import com.weave.agreement.exception.AgreementErrorCode;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.mail.client.GmailApiClient;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.dto.MailConnectionView;
import com.weave.mail.exception.GmailApiException;
import com.weave.mail.exception.GmailTokenRevokedException;
import com.weave.mail.exception.MailErrorCode;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.service.TokenCipher;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Properties;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProposalGmailDraftService {
    private final ProposalPdfService pdfs;
    private final AgreementService agreements;
    private final MailConnectionRepository connections;
    private final TokenCipher cipher;
    private final GmailApiClient gmail;
    private final GmailProperties properties;
    private final Clock clock;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public String create(CurrentMember member, UUID proposalId, String contentHash, UUID approvalId,
                         String to, String subject, String body) {
        var connection = connections.findByCompanyMemberId(member.companyMemberId())
                .orElseThrow(() -> new BusinessException(MailErrorCode.CONNECTION_NOT_FOUND));
        if (!MailConnectionView.from(connection, OffsetDateTime.now(clock), properties.refreshTokenTtlDays()).canCompose()) {
            throw new BusinessException(MailErrorCode.COMPOSE_SCOPE_REQUIRED);
        }
        var selected = agreements.getProposal(proposalId, member.companyMemberId());
        var versions = agreements.listVersions(selected.reviewVersionId(), member.companyMemberId());
        if (versions.isEmpty() || !proposalId.equals(versions.get(0).proposalVersionId())) {
            throw new BusinessException(AgreementErrorCode.PROPOSAL_PDF_STALE);
        }
        // 다운로드와 동일한 접근·승인·최신성 검사를 두 PDF 모두에 적용한다.
        var quote = pdfs.generate(member, proposalId, DocumentKind.QUOTATION, contentHash, approvalId, true);
        var agreement = pdfs.generate(member, proposalId, DocumentKind.AGREEMENT_DRAFT, contentHash, approvalId, true);
        try {
            MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(connection.getEmailAddress());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(body, false);
            helper.addAttachment(quote.fileName(), new ByteArrayResource(quote.bytes()), "application/pdf");
            helper.addAttachment(agreement.fileName(), new ByteArrayResource(agreement.bytes()), "application/pdf");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            message.writeTo(bytes);
            return gmail.createDraft(cipher.decrypt(connection.getRefreshTokenEnc()),
                    Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray()));
        } catch (GmailTokenRevokedException e) {
            throw new BusinessException(MailErrorCode.CONNECTION_REVOKED);
        } catch (GmailApiException e) {
            throw new BusinessException(MailErrorCode.GMAIL_UNAVAILABLE);
        } catch (java.io.IOException | jakarta.mail.MessagingException e) {
            throw new IllegalStateException("Gmail 초안 구성 실패", e);
        }
    }
}
