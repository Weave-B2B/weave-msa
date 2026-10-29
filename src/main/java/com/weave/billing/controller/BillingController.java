package com.weave.billing.controller;
import static com.weave.billing.dto.BillingDtos.*;
import com.weave.billing.service.BillingService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1/billing") @RequiredArgsConstructor
public class BillingController {
 private static final String ACTOR="X-Company-Member-Id"; private final BillingService service;
 @GetMapping("/agreement-items/{id}/execution-eligibility") public EligibilityView eligibility(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id){return service.executionEligibility(id,a);}
 @PostMapping("/executions") public ResponseEntity<ExecutionView> create(@RequestHeader(ACTOR)UUID a,@Valid @RequestBody ExecutionCreate r){var x=service.createExecution(r,a);return ResponseEntity.created(URI.create("/api/v1/billing/executions/"+x.id())).body(x);}
 @GetMapping("/executions/{id}") public ExecutionView execution(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id){return service.getExecution(id,a);}
 @PatchMapping("/executions/{id}/status") public ExecutionView status(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id,@Valid @RequestBody StatusChange r){return service.changeStatus(id,r,a);}
 @PostMapping("/executions/{id}/results") public ExecutionView result(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id,@Valid @RequestBody ExecutionResult r){return service.saveResult(id,r,a,false);}
 @PatchMapping("/executions/{id}/results") public ExecutionView updateResult(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id,@Valid @RequestBody ExecutionResult r){return service.saveResult(id,r,a,true);}
 @PostMapping("/executions/{id}/acceptances") public ResponseEntity<AcceptanceView> acceptance(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id,@Valid @RequestBody AcceptanceCreate r){return ResponseEntity.status(201).body(service.recordAcceptance(id,r,a));}
 @GetMapping("/executions/{id}/acceptance") public AcceptanceAndConditionsView acceptance(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id){return service.getAcceptanceAndConditions(id,a);}
 @GetMapping("/agreement-items/{id}/billing-eligibility") public AmountValidation billingEligibility(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id){return service.validateAmount(id,a);}
 @PostMapping("/candidates") public ResponseEntity<CandidateView> candidate(@RequestHeader(ACTOR)UUID a,@Valid @RequestBody CandidateCreate r){return ResponseEntity.status(201).body(service.createCandidate(r,a));}
 @GetMapping("/projects/{id}/candidates") public List<CandidateView> candidates(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id){return service.listCandidates(id,a);}
 @PostMapping("/invoices") public ResponseEntity<InvoiceView> invoice(@RequestHeader(ACTOR)UUID a,@Valid @RequestBody InvoiceCreate r){return ResponseEntity.status(201).body(service.createInvoice(r,a));}
 @GetMapping("/projects/{id}/invoices") public List<InvoiceView> invoices(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id){return service.listInvoices(id,a);}
 @GetMapping("/invoices/{id}") public InvoiceView invoice(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id){return service.getInvoice(id,a);}
 @PatchMapping("/invoices/{id}") public InvoiceView invoice(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id,@Valid @RequestBody InvoiceUpdate r){return service.updateInvoice(id,r,a);}
 @GetMapping(value="/invoices/{id}/document",produces=MediaType.APPLICATION_PDF_VALUE) public ResponseEntity<byte[]> document(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id,@RequestParam(defaultValue="inline")String disposition){var headers=new HttpHeaders();headers.setContentDisposition("attachment".equals(disposition)?ContentDisposition.attachment().filename("invoice-"+id+".pdf").build():ContentDisposition.inline().filename("invoice-"+id+".pdf").build());return new ResponseEntity<>(service.pdf(id,a),headers,HttpStatus.OK);}
 @PostMapping("/invoices/{id}/issues") public ResponseEntity<BillingRecordView> issue(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id,@Valid @RequestBody IssueInvoice r){return ResponseEntity.status(201).body(service.issue(id,r,a));}
 @GetMapping("/agreement-items/{id}/amount-validation") public AmountValidation amount(@RequestHeader(ACTOR)UUID a,@PathVariable UUID id){return service.validateAmount(id,a);}
}
