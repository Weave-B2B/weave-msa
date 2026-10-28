package com.weave.agreement.controller;

import static com.weave.agreement.dto.AgreementDtos.*;

import com.weave.agreement.service.AgreementService;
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
    private static final String ACTOR_HEADER = "X-Company-Member-Id";
    private final AgreementService agreementService;

    @PostMapping("/proposal-ai-jobs")
    public ResponseEntity<AiDraftResponse> requestAiDraft(@RequestHeader(ACTOR_HEADER) UUID actorId,
            @Valid @RequestBody AiDraftRequest request) {
        return ResponseEntity.accepted().body(agreementService.requestAiDraft(request, actorId));
    }

    @PostMapping("/proposals")
    public ResponseEntity<ProposalResponse> createVersion(@RequestHeader(ACTOR_HEADER) UUID actorId,
            @Valid @RequestBody ProposalCreateRequest request) {
        ProposalResponse response = agreementService.createVersion(request, actorId);
        return ResponseEntity.created(URI.create("/api/v1/agreements/proposals/" + response.proposalVersionId()))
                .body(response);
    }

    @GetMapping("/reviews/{reviewVersionId}/proposals")
    public List<ProposalResponse> listVersions(@RequestHeader(ACTOR_HEADER) UUID actorId,
            @PathVariable UUID reviewVersionId) {
        return agreementService.listVersions(reviewVersionId, actorId);
    }

    @GetMapping("/proposals/{proposalVersionId}")
    public ProposalResponse getProposal(@RequestHeader(ACTOR_HEADER) UUID actorId,
            @PathVariable UUID proposalVersionId) {
        return agreementService.getProposal(proposalVersionId, actorId);
    }

    @PatchMapping("/proposals/{proposalVersionId}")
    public ProposalResponse updateDraft(@RequestHeader(ACTOR_HEADER) UUID actorId,
            @PathVariable UUID proposalVersionId, @Valid @RequestBody ProposalUpdateRequest request) {
        return agreementService.updateDraft(proposalVersionId, request, actorId);
    }

    @PostMapping("/proposals/{proposalVersionId}/deliveries")
    public ResponseEntity<DeliveryResponse> recordDelivery(@RequestHeader(ACTOR_HEADER) UUID actorId,
            @PathVariable UUID proposalVersionId, @Valid @RequestBody DeliveryCreateRequest request) {
        DeliveryResponse response = agreementService.recordDelivery(proposalVersionId, request, actorId);
        return ResponseEntity.created(URI.create("/api/v1/agreements/deliveries/" + response.deliveryRecordId()))
                .body(response);
    }

    @GetMapping("/reviews/{reviewVersionId}/history")
    public List<HistoryEvent> getHistory(@RequestHeader(ACTOR_HEADER) UUID actorId,
            @PathVariable UUID reviewVersionId) {
        return agreementService.getHistory(reviewVersionId, actorId);
    }

    @PostMapping("/deliveries/{deliveryRecordId}/responses")
    public ResponseEntity<CustomerResponseView> recordResponse(@RequestHeader(ACTOR_HEADER) UUID actorId,
            @PathVariable UUID deliveryRecordId,
            @Valid @RequestBody CustomerResponseCreateRequest request) {
        CustomerResponseView response = agreementService.recordResponse(deliveryRecordId, request, actorId);
        return ResponseEntity.created(URI.create("/api/v1/agreements/responses/" + response.customerResponseId()))
                .body(response);
    }
}
