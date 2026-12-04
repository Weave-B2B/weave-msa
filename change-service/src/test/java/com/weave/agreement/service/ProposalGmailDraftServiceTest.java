package com.weave.agreement.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.weave.agreement.service.ProposalPdfService.DocumentKind;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.mail.client.GmailApiClient;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.facade.GmailDraftFacade;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.service.TokenCipher;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ProposalGmailDraftServiceTest {
    private final ProposalPdfService pdfs = mock(ProposalPdfService.class);
    private final AgreementService agreements = mock(AgreementService.class);
    private final MailConnectionRepository connections = mock(MailConnectionRepository.class);
    private final TokenCipher cipher = mock(TokenCipher.class);
    private final GmailApiClient gmail = mock(GmailApiClient.class);
    private final GmailProperties properties = mock(GmailProperties.class);
    private final Clock clock = Clock.systemUTC();
    private final ProposalGmailDraftService service = new ProposalGmailDraftService(pdfs, agreements, new GmailDraftFacade(connections, cipher, gmail, properties, clock));
    private final CurrentMember member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.PM);
    private final UUID proposal = UUID.randomUUID(), approval = UUID.randomUUID();

    private MailConnection connection(boolean compose) {
        when(properties.refreshTokenTtlDays()).thenReturn(null);
        var c = MailConnection.connect(member.companyMemberId(), "sender@example.com", "encrypted", OffsetDateTime.now(clock));
        if (compose) c.upgradeComposePermission("encrypted", OffsetDateTime.now(clock));
        when(connections.findByCompanyMemberId(member.companyMemberId())).thenReturn(Optional.of(c));
        if (compose) {
            var selected = mock(com.weave.agreement.dto.AgreementDtos.ProposalResponse.class);
            UUID review = UUID.randomUUID();
            when(selected.reviewVersionId()).thenReturn(review);
            when(selected.proposalVersionId()).thenReturn(proposal);
            when(agreements.getProposal(proposal, member.companyMemberId())).thenReturn(selected);
            when(agreements.listVersions(review, member.companyMemberId())).thenReturn(java.util.List.of(selected));
        }
        return c;
    }

    @Test
    void createsDraftWithBothApprovedPdfs() throws Exception {
        connection(true);
        when(pdfs.generate(member, proposal, DocumentKind.QUOTATION, "hash", approval, true))
                .thenReturn(new ProposalPdfService.Pdf("quote.pdf", "quote".getBytes()));
        when(pdfs.generate(member, proposal, DocumentKind.AGREEMENT_DRAFT, "hash", approval, true))
                .thenReturn(new ProposalPdfService.Pdf("agreement.pdf", "agreement".getBytes()));
        when(cipher.decrypt("encrypted")).thenReturn("token");
        when(gmail.createDraft(eq("token"), anyString())).thenReturn("draft-id");
        assertThat(service.create(member, proposal, "hash", approval, "customer@example.com", "제목", "본문")).isEqualTo("draft-id");
        var raw = ArgumentCaptor.forClass(String.class);
        verify(gmail).createDraft(eq("token"), raw.capture());
        var message = new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(Base64.getUrlDecoder().decode(raw.getValue())));
        assertThat(message.getSubject()).isEqualTo("제목");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("customer@example.com");
        var parts = (MimeMultipart) message.getContent();
        assertThat(parts.getCount()).isEqualTo(3);
        assertThat(parts.getBodyPart(1).getFileName()).isEqualTo("quote.pdf");
        assertThat(parts.getBodyPart(2).getFileName()).isEqualTo("agreement.pdf");
    }

    @Test
    void missingComposePermissionDoesNotGenerateOrCallGmail() {
        connection(false);
        assertThatThrownBy(() -> service.create(member, proposal, "hash", approval, "customer@example.com", "제목", "본문"))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(pdfs, gmail, cipher);
    }

    @Test
    void pdfValidationFailurePreventsDraftCreation() {
        connection(true);
        when(pdfs.generate(member, proposal, DocumentKind.QUOTATION, "hash", approval, true)).thenThrow(new IllegalStateException("stale"));
        assertThatThrownBy(() -> service.create(member, proposal, "hash", approval, "customer@example.com", "제목", "본문"))
                .hasMessage("stale");
        verifyNoInteractions(gmail, cipher);
    }

    @Test
    void olderProposalCannotBeAttached() {
        connection(true);
        var selected = agreements.getProposal(proposal, member.companyMemberId());
        var newer = mock(com.weave.agreement.dto.AgreementDtos.ProposalResponse.class);
        when(newer.proposalVersionId()).thenReturn(UUID.randomUUID());
        when(agreements.listVersions(selected.reviewVersionId(), member.companyMemberId()))
                .thenReturn(java.util.List.of(newer, selected));
        assertThatThrownBy(() -> service.create(member, proposal, "hash", approval, "customer@example.com", "제목", "본문"))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(pdfs, gmail, cipher);
    }
}
