package com.weave.billing.controller;
import com.weave.billing.dto.SettlementDtos.*;
import com.weave.billing.service.SettlementPlanService;
import com.weave.global.auth.CurrentMember;
import java.util.UUID;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
@RestController @RequiredArgsConstructor @RequestMapping("/api/v1/billing/projects/{id}")
public class SettlementPlanController {
 private final SettlementPlanService settlements;
 @GetMapping("/settlement-plan") public View plan(CurrentMember m,@PathVariable UUID id){return settlements.get(id,m.companyMemberId());}
 @PutMapping("/settlement-plan") public View plan(CurrentMember m,@PathVariable UUID id,@Valid @RequestBody Save request){return settlements.save(id,request,m.companyMemberId());}
 @PostMapping("/settlement-plan/receipts") public View receipt(CurrentMember m,@PathVariable UUID id,@Valid @RequestBody Receipt request){return settlements.receive(id,request,m.companyMemberId());}
 @GetMapping("/financial-changes") public java.util.List<SettlementPlanService.FinancialChange> financialChanges(CurrentMember m,@PathVariable UUID id){return settlements.financialChanges(id,m.companyMemberId());}
}
