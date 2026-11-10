package com.weave.billing.controller;
import static com.weave.billing.dto.BillingDtos.*;
import com.weave.billing.service.BillingService;
import com.weave.global.auth.CurrentMember;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1/billing") @RequiredArgsConstructor
public class BillingController {
 private final BillingService service;
 @GetMapping("/agreement-items/{id}/execution-eligibility") public EligibilityView eligibility(CurrentMember m,@PathVariable UUID id){return service.executionEligibility(id,m.companyMemberId());}
 @PostMapping("/executions") public ResponseEntity<ExecutionView> create(CurrentMember m,@Valid @RequestBody ExecutionCreate r){var x=service.createExecution(r,m.companyMemberId());return ResponseEntity.created(URI.create("/api/v1/billing/executions/"+x.id())).body(x);}
 @GetMapping("/executions/{id}") public ExecutionView execution(CurrentMember m,@PathVariable UUID id){return service.getExecution(id,m.companyMemberId());}
 @PatchMapping("/executions/{id}/status") public ExecutionView status(CurrentMember m,@PathVariable UUID id,@Valid @RequestBody StatusChange r){return service.changeStatus(id,r,m.companyMemberId());}
 @PostMapping("/executions/{id}/results") public ExecutionView result(CurrentMember m,@PathVariable UUID id,@Valid @RequestBody ExecutionResult r){return service.saveResult(id,r,m.companyMemberId(),false);}
 @PatchMapping("/executions/{id}/results") public ExecutionView updateResult(CurrentMember m,@PathVariable UUID id,@Valid @RequestBody ExecutionResult r){return service.saveResult(id,r,m.companyMemberId(),true);}
 @PostMapping("/executions/{id}/acceptances") public ResponseEntity<AcceptanceView> acceptance(CurrentMember m,@PathVariable UUID id,@Valid @RequestBody AcceptanceCreate r){return ResponseEntity.status(201).body(service.recordAcceptance(id,r,m.companyMemberId()));}
 @GetMapping("/executions/{id}/acceptance") public AcceptanceAndConditionsView acceptance(CurrentMember m,@PathVariable UUID id){return service.getAcceptanceAndConditions(id,m.companyMemberId());}
 @PostMapping("/agreements/{id}/conditions") public ResponseEntity<ConditionView> condition(CurrentMember m,@PathVariable UUID id,@Valid @RequestBody ConditionCreate r){return ResponseEntity.status(201).body(service.createCondition(id,r,m.companyMemberId()));}
 @GetMapping("/agreements/{id}/conditions") public List<ConditionView> conditions(CurrentMember m,@PathVariable UUID id){return service.listConditions(id,m.companyMemberId());}
 @PatchMapping("/conditions/{id}/status") public ConditionView conditionStatus(CurrentMember m,@PathVariable UUID id,@Valid @RequestBody ConditionStatusChange r){return service.changeConditionStatus(id,r,m.companyMemberId());}
 @GetMapping("/agreement-items/{id}/billing-eligibility") public BillingEligibilityView billingEligibility(CurrentMember m,@PathVariable UUID id){return service.billingEligibility(id,m.companyMemberId());}
 @PostMapping("/candidates") public ResponseEntity<CandidateView> candidate(CurrentMember m,@Valid @RequestBody CandidateCreate r){return ResponseEntity.status(201).body(service.createCandidate(r,m.companyMemberId()));}
 @GetMapping("/projects/{id}/candidates") public List<CandidateView> candidates(CurrentMember m,@PathVariable UUID id){return service.listCandidates(id,m.companyMemberId());}
 @PostMapping("/invoices") public ResponseEntity<InvoiceView> invoice(CurrentMember m,@Valid @RequestBody InvoiceCreate r){return ResponseEntity.status(201).body(service.createInvoice(r,m.companyMemberId()));}
 @GetMapping("/projects/{id}/invoices") public List<InvoiceView> invoices(CurrentMember m,@PathVariable UUID id){return service.listInvoices(id,m.companyMemberId());}
 @GetMapping("/invoices/{id}") public InvoiceView invoice(CurrentMember m,@PathVariable UUID id){return service.getInvoice(id,m.companyMemberId());}
 @PatchMapping("/invoices/{id}") public InvoiceView invoice(CurrentMember m,@PathVariable UUID id,@Valid @RequestBody InvoiceUpdate r){return service.updateInvoice(id,r,m.companyMemberId());}
 @GetMapping(value="/invoices/{id}/document",produces=MediaType.APPLICATION_PDF_VALUE) public ResponseEntity<byte[]> document(CurrentMember m,@PathVariable UUID id,@RequestParam(defaultValue="inline")String disposition){var headers=new HttpHeaders();headers.setContentDisposition("attachment".equals(disposition)?ContentDisposition.attachment().filename("invoice-"+id+".pdf").build():ContentDisposition.inline().filename("invoice-"+id+".pdf").build());return new ResponseEntity<>(service.pdf(id,m.companyMemberId()),headers,HttpStatus.OK);}
 @PostMapping("/invoices/{id}/issues") public ResponseEntity<BillingRecordView> issue(CurrentMember m,@PathVariable UUID id,@Valid @RequestBody IssueInvoice r){return ResponseEntity.status(201).body(service.issue(id,r,m.companyMemberId()));}
 @GetMapping("/agreement-items/{id}/amount-validation") public AmountValidation amount(CurrentMember m,@PathVariable UUID id){return service.validateAmount(id,m.companyMemberId());}
}
