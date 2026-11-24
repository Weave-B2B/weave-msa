package com.weave.agreement.controller;

import static com.weave.agreement.dto.AgreementDtos.*;

import com.weave.agreement.service.AgreementService;
import com.weave.global.auth.CurrentMember;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/agreements")
@RequiredArgsConstructor
public class AgreementController {
    private final AgreementService agreementService;

    @PostMapping("/proposal-ai-jobs")
    public ResponseEntity<AiDraftResponse> requestAiDraft(CurrentMember member,
            @Valid @RequestBody AiDraftRequest request) {
        return ResponseEntity.accepted().body(
                agreementService.requestAiDraft(request, member.companyMemberId()));
    }

    @PostMapping("/proposals")
    public ResponseEntity<ProposalResponse> createVersion(CurrentMember member,
            @Valid @RequestBody ProposalCreateRequest request) {
        ProposalResponse response = agreementService.createVersion(request, member.companyMemberId());
        return ResponseEntity.created(URI.create("/api/v1/agreements/proposals/" + response.proposalVersionId()))
                .body(response);
    }

    @GetMapping("/reviews/{reviewVersionId}/proposals")
    public List<ProposalResponse> listVersions(CurrentMember member,
            @PathVariable UUID reviewVersionId) {
        return agreementService.listVersions(reviewVersionId, member.companyMemberId());
    }

    @GetMapping("/proposals/{proposalVersionId}")
    public ProposalResponse getProposal(CurrentMember member,
            @PathVariable UUID proposalVersionId) {
        return agreementService.getProposal(proposalVersionId, member.companyMemberId());
    }

    @PatchMapping("/proposals/{proposalVersionId}")
    public ProposalResponse updateDraft(CurrentMember member,
            @PathVariable UUID proposalVersionId, @Valid @RequestBody ProposalUpdateRequest request) {
        return agreementService.updateDraft(proposalVersionId, request, member.companyMemberId());
    }

    @PostMapping("/proposals/{proposalVersionId}/deliveries")
    public ResponseEntity<DeliveryResponse> recordDelivery(CurrentMember member,
            @PathVariable UUID proposalVersionId, @Valid @RequestBody DeliveryCreateRequest request) {
        DeliveryResponse response = agreementService.recordDelivery(
                proposalVersionId, request, member.companyMemberId());
        return ResponseEntity.created(URI.create("/api/v1/agreements/deliveries/" + response.deliveryRecordId()))
                .body(response);
    }

    @GetMapping("/reviews/{reviewVersionId}/history")
    public List<HistoryEvent> getHistory(CurrentMember member,
            @PathVariable UUID reviewVersionId) {
        return agreementService.getHistory(reviewVersionId, member.companyMemberId());
    }

    @PostMapping("/deliveries/{deliveryRecordId}/responses")
    public ResponseEntity<CustomerResponseView> recordResponse(CurrentMember member,
            @PathVariable UUID deliveryRecordId,
            @Valid @RequestBody CustomerResponseCreateRequest request) {
        CustomerResponseView response = agreementService.recordResponse(
                deliveryRecordId, request, member.companyMemberId());
        return ResponseEntity.created(URI.create("/api/v1/agreements/responses/" + response.customerResponseId()))
                .body(response);
    }
}
