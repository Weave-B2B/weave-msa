package com.weave.mail.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.mail.service.ChangeRequestMailService;
import com.weave.mail.service.ChangeRequestQuotationAttachmentService.QuotationRef;
import com.weave.mail.service.ChangeRequestQuotationAttachmentService.AttachmentView;
import com.weave.mail.service.ChangeRequestMailService.DraftResult;
import com.weave.mail.service.ChangeRequestMailService.ReplyHistoryItem;
import com.weave.mail.service.ChangeRequestMailService.SendResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 변경 요청 기준 고객 회신 메일 임시저장 및 Gmail 발송 API.
 * 견적서·합의서가 없는 케이스(범위 확인, 범위 내 요청, 추가 정보 요청 등)에도 사용한다.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}")
@RequiredArgsConstructor
public class ChangeRequestMailController {

    private final ChangeRequestMailService mailService;

    public record DraftRequest(
            @NotBlank @Email @Size(max = 320) @Pattern(regexp = "[^\\r\\n,;<>]*") String to,
            @NotBlank @Size(max = 300) @Pattern(regexp = "[^\\r\\n]*") String subject,
            @NotBlank @Size(max = 20000) String body,
            @Valid QuotationRef quotation
    ) {}

    public record SendRequest(
            @NotBlank @Email @Size(max = 320) @Pattern(regexp = "[^\\r\\n,;<>]*") String to,
            @NotBlank @Size(max = 300) @Pattern(regexp = "[^\\r\\n]*") String subject,
            @NotBlank @Size(max = 20000) String body,
            @NotBlank @Size(max = 100) @Pattern(regexp = "[A-Za-z0-9_.:-]+") String idempotencyKey,
            @Valid QuotationRef quotation
    ) {}

    @PostMapping("/gmail-drafts")
    public DraftResult createDraft(
            CurrentMember member,
            @PathVariable UUID projectId,
            @PathVariable UUID changeRequestId,
            @Valid @RequestBody DraftRequest request
    ) {
        return mailService.createDraft(member, projectId, changeRequestId, request.to(), request.subject(), request.body(), request.quotation());
    }

    @PostMapping("/gmail-send")
    public SendResult sendReply(
            CurrentMember member,
            @PathVariable UUID projectId,
            @PathVariable UUID changeRequestId,
            @Valid @RequestBody SendRequest request
    ) {
        return mailService.sendReply(
                member,
                projectId,
                changeRequestId,
                request.to(),
                request.subject(),
                request.body(),
                request.idempotencyKey(),
                request.quotation()
        );
    }

    @GetMapping("/gmail-attachment")
    public AttachmentView attachment(CurrentMember member, @PathVariable UUID projectId, @PathVariable UUID changeRequestId) {
        return mailService.attachment(member, projectId, changeRequestId);
    }

    @GetMapping("/gmail-replies")
    public List<ReplyHistoryItem> listReplies(
            CurrentMember member,
            @PathVariable UUID projectId,
            @PathVariable UUID changeRequestId
    ) {
        return mailService.listSentReplies(member, projectId, changeRequestId);
    }
}
