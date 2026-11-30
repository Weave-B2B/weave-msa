package com.weave.agreement.controller;

import com.weave.agreement.dto.InternalAgreementItemResponse;
import com.weave.agreement.dto.InternalAgreementProjectResponse;
import com.weave.agreement.facade.AgreementFacade;
import java.util.UUID;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class InternalAgreementController {
    private final AgreementFacade facade;
    @GetMapping("/internal/v1/agreements/items/{agreementItemId}")
    public InternalAgreementItemResponse item(@PathVariable UUID agreementItemId) {
        var item = facade.getAgreementItem(agreementItemId);
        return new InternalAgreementItemResponse(item.agreementItemId(), item.changeAgreementId(), item.projectId(),
                item.agreedAmount(), item.currency(), item.chargeType().name(), item.completionRequired(), item.acceptanceRequired());
    }
    @GetMapping("/internal/v1/agreements/{agreementId}/project")
    public InternalAgreementProjectResponse project(@PathVariable UUID agreementId) {
        return new InternalAgreementProjectResponse(facade.getAgreement(agreementId).projectId());
    }

    @GetMapping("/internal/v1/agreements/finalized-amounts")
    public List<AgreementFacade.FinalizedAgreementAmount> finalizedAmounts(@RequestParam UUID projectId) {
        return facade.listFinalizedAmounts(projectId);
    }

    @GetMapping("/internal/v1/agreements/finalized-budget-items")
    public List<AgreementFacade.FinalizedBudgetItem> finalizedBudgetItems(@RequestParam UUID projectId) {
        return facade.finalizedBudgetItems(projectId);
    }

    @PostMapping("/internal/v1/agreements/finalized-items/exists")
    public Exists finalizedItems(@RequestBody Ids request) {
        return new Exists(facade.hasFinalizedItems(request.ids()));
    }

    public record Ids(List<UUID> ids) {}
    public record Exists(boolean exists) {}
}
