package com.weave.billing.service;
import static com.weave.billing.dto.BillingDtos.*;
import com.weave.billing.domain.*;
import com.weave.billing.dto.AgreementItemSnapshot;
import com.weave.billing.entity.*;
import com.weave.billing.exception.BillingErrorCode;
import com.weave.billing.integration.BillingExternalGateway;
import com.weave.billing.repository.*;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.math.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class BillingService {
 private final ExecutionRepository executions; private final ActualEffortRepository efforts;
 private final AcceptanceRecordRepository acceptances; private final AcceptanceEvidenceRepository acceptanceEvidence;
 private final BillingConditionRepository conditions;
 private final BillingCandidateRepository candidates; private final InvoiceDraftRepository drafts;
 private final InvoiceItemRepository invoiceItems; private final BillingRecordRepository records;
 private final BillingEvidenceRepository billingEvidence; private final ExecutionStatusHistoryRepository histories;
 private final BillingExternalGateway gateway; private final Clock clock;
 private final InvoicePdfRenderer pdfRenderer;

 public EligibilityView executionEligibility(UUID agreementItemId, UUID actor) {
  var a=item(agreementItemId); gateway.assertProjectAccess(actor,a.projectId()); var blockers=new ArrayList<String>();
  if(!a.internallyApproved()) blockers.add("INTERNAL_APPROVAL_REQUIRED");
  if(!a.customerApproved()) blockers.add("CUSTOMER_APPROVAL_REQUIRED");
  if("REJECTED".equals(a.chargeType())) blockers.add("AGREEMENT_REJECTED");
  return new EligibilityView(agreementItemId,blockers.isEmpty(),blockers);
 }
 @Transactional public ExecutionView createExecution(ExecutionCreate req,UUID actor){
  var eligibility=executionEligibility(req.agreementItemId(),actor); if(!eligibility.executable()) throw new BusinessException(BillingErrorCode.EXECUTION_NOT_ALLOWED);
  if(executions.findByAgreementItemId(req.agreementItemId()).isPresent()) throw new BusinessException(GlobalErrorCode.CONFLICT,"이미 실행이 등록되었습니다.");
  return view(executions.save(Execution.create(req.agreementItemId(),actor,now())));
 }
 public ExecutionView getExecution(UUID id,UUID actor){ var e=execution(id); access(e,actor); return view(e); }
 @Transactional public ExecutionView changeStatus(UUID id,StatusChange req,UUID actor){ var e=lockExecution(id); access(e,actor);
  if(!ExecutionTransitions.allows(e.getExecutionStatus(),req.status())) throw new BusinessException(BillingErrorCode.INVALID_STATUS_TRANSITION);
  if(req.status()==ExecutionStatus.COMPLETED && req.completedDate()==null) throw new BusinessException(GlobalErrorCode.INVALID_INPUT,"완료일이 필요합니다.");
  var from=e.getExecutionStatus(); e.changeStatus(req.status(),req.completedDate()); histories.save(ExecutionStatusHistory.create(e,from,req.status(),req.reason(),actor,now())); return view(e); }
 @Transactional public ExecutionView saveResult(UUID id,ExecutionResult req,UUID actor,boolean update){ var e=lockExecution(id); access(e,actor);
  if(e.getExecutionStatus()==ExecutionStatus.CANCELLED) throw new BusinessException(BillingErrorCode.INVALID_STATUS_TRANSITION);
  if(update) efforts.deleteAll(efforts.findByExecutionExecutionId(id));
  else if(!efforts.findByExecutionExecutionId(id).isEmpty()) throw new BusinessException(GlobalErrorCode.CONFLICT,"실제 공수가 이미 등록되었습니다.");
  for(var x:req.efforts()){ gateway.validateJobRole(item(e.getAgreementItemId()).projectId(),x.jobRoleId()); efforts.save(ActualEffort.create(e,x.jobRoleId(),md(x.actualMd()),moneyNullable(x.actualInternalRate()),x.note(),actor,now())); }
  e.updateResult(req.actualScheduleImpact(),req.completedDate()); return view(e); }
 @Transactional public AcceptanceView recordAcceptance(UUID executionId,AcceptanceCreate req,UUID actor){ var e=lockExecution(executionId); var a=item(e.getAgreementItemId()); gateway.assertCanApprove(actor,a.projectId());
  if(e.getExecutionStatus()!=ExecutionStatus.COMPLETED) throw new BusinessException(BillingErrorCode.INVALID_STATUS_TRANSITION,"실행 완료 후 검수할 수 있습니다.");
  var files=req.evidenceFileIds()==null?List.<UUID>of():req.evidenceFileIds().stream().distinct().toList(); gateway.validateAcceptanceEvidenceFiles(a.projectId(),files);
  var r=acceptances.save(AcceptanceRecord.create(e,req.status(),req.note(),req.confirmedAt()==null?now():req.confirmedAt(),actor));
  acceptanceEvidence.saveAll(files.stream().map(f->AcceptanceEvidence.create(r,f)).toList()); return new AcceptanceView(r.getAcceptanceRecordId(),executionId,r.getAcceptanceStatus(),r.getAcceptanceNote(),r.getAcceptanceConfirmedAt(),files); }
 public AcceptanceView getAcceptance(UUID executionId,UUID actor){ var e=execution(executionId); access(e,actor); var r=acceptances.findFirstByExecutionExecutionIdOrderByAcceptanceConfirmedAtDesc(executionId).orElseThrow(()->new BusinessException(GlobalErrorCode.NOT_FOUND,"검수 결과가 없습니다.")); return new AcceptanceView(r.getAcceptanceRecordId(),executionId,r.getAcceptanceStatus(),r.getAcceptanceNote(),r.getAcceptanceConfirmedAt(),List.of()); }
 public AcceptanceAndConditionsView getAcceptanceAndConditions(UUID executionId,UUID actor){var e=execution(executionId);var a=item(e.getAgreementItemId());gateway.assertProjectAccess(actor,a.projectId());var acceptance=getAcceptance(executionId,actor);var conditionViews=conditions.findByChangeAgreementId(a.agreementId()).stream().map(c->new ConditionView(c.getBillingConditionId(),c.getConditionText(),c.getConditionStatus(),c.getFileObjectId(),c.getCheckedAt())).toList();return new AcceptanceAndConditionsView(acceptance,conditionViews);}
 @Transactional public CandidateView createCandidate(CandidateCreate req,UUID actor){ var a=item(req.agreementItemId()); gateway.assertProjectAccess(actor,a.projectId());
  if(!"PAID".equals(a.chargeType())||a.agreedAmount().signum()<=0) throw new BusinessException(BillingErrorCode.EXECUTION_NOT_ALLOWED,"유상 합의 항목만 청구할 수 있습니다.");
  var e=executions.findByAgreementItemId(req.agreementItemId()).orElseThrow(()->new BusinessException(BillingErrorCode.EXECUTION_NOT_FOUND));
  if(e.getExecutionStatus()!=ExecutionStatus.COMPLETED) throw new BusinessException(BillingErrorCode.EXECUTION_NOT_ALLOWED);
  if(a.acceptanceRequired()&&!accepted(e.getExecutionId())) throw new BusinessException(BillingErrorCode.ACCEPTANCE_REQUIRED);
  if(candidates.findByAgreementItemId(req.agreementItemId()).isPresent()) throw new BusinessException(GlobalErrorCode.CONFLICT,"청구 후보가 이미 존재합니다.");
  var c=candidates.save(BillingCandidate.create(a.projectId(),a.agreementItemId(),req.billingRatio(),BillingEligibilityStatus.ELIGIBLE,now())); return candidateView(c,a); }
 public List<CandidateView> listCandidates(UUID projectId,UUID actor){ gateway.assertProjectAccess(actor,projectId); return candidates.findByProjectIdAndEligibilityStatus(projectId,BillingEligibilityStatus.ELIGIBLE).stream().map(c->candidateView(c,item(c.getAgreementItemId()))).toList(); }
 @Transactional public InvoiceView createInvoice(InvoiceCreate req,UUID actor){ gateway.assertProjectAccess(actor,req.projectId()); var locked=lockCandidates(req.items()); validateLines(req.projectId(),req.items(),locked); var subtotal=sum(req.items()); var d=drafts.save(InvoiceDraft.create(req.projectId(),req.description(),subtotal,money(req.taxAmount()),subtotal.add(money(req.taxAmount())),req.billingDate(),req.dueDate(),actor,now())); var lines=req.items().stream().map(x->InvoiceItem.create(d,find(locked,x.billingCandidateId()),money(x.amount()))).toList(); invoiceItems.saveAll(lines); return invoiceView(d,lines,InvoiceStatus.DRAFT); }
 public List<InvoiceView> listInvoices(UUID projectId,UUID actor){ gateway.assertProjectAccess(actor,projectId); return drafts.findByProjectIdOrderByCreatedAtDesc(projectId).stream().map(this::invoiceView).toList(); }
 public InvoiceView getInvoice(UUID id,UUID actor){ var d=draft(id); gateway.assertProjectAccess(actor,d.getProjectId()); return invoiceView(d); }
 @Transactional public InvoiceView updateInvoice(UUID id,InvoiceUpdate req,UUID actor){ var d=drafts.findWithLockByInvoiceDraftId(id).orElseThrow(()->new BusinessException(BillingErrorCode.INVOICE_NOT_FOUND)); gateway.assertProjectAccess(actor,d.getProjectId()); if(records.findByInvoiceDraftInvoiceDraftId(id).isPresent()) throw new BusinessException(BillingErrorCode.INVOICE_ALREADY_ISSUED); var locked=lockCandidates(req.items()); validateLines(d.getProjectId(),req.items(),locked); invoiceItems.deleteAll(invoiceItems.findByInvoiceDraftInvoiceDraftId(id)); var subtotal=sum(req.items()); d.update(req.description(),subtotal,money(req.taxAmount()),subtotal.add(money(req.taxAmount())),req.billingDate(),req.dueDate()); var lines=req.items().stream().map(x->InvoiceItem.create(d,find(locked,x.billingCandidateId()),money(x.amount()))).toList(); invoiceItems.saveAll(lines); return invoiceView(d,lines,InvoiceStatus.DRAFT); }
 @Transactional public BillingRecordView issue(UUID id,IssueInvoice req,UUID actor){ var d=drafts.findWithLockByInvoiceDraftId(id).orElseThrow(()->new BusinessException(BillingErrorCode.INVOICE_NOT_FOUND)); gateway.assertCanApprove(actor,d.getProjectId()); if(records.findByInvoiceDraftInvoiceDraftId(id).isPresent()||records.existsByExternalInvoiceNumber(req.externalInvoiceNumber())) throw new BusinessException(BillingErrorCode.DUPLICATE_ISSUE); var lines=invoiceItems.findByInvoiceDraftInvoiceDraftId(id); for(var line:lines){ var c=line.getBillingCandidate(); var a=item(c.getAgreementItemId()); var next=invoiceItems.sumIssuedByCandidateId(c.getBillingCandidateId()).add(line.getBilledAmount()); var limit=candidateLimit(c,a); if(next.compareTo(limit)>0) throw new BusinessException(BillingErrorCode.AMOUNT_EXCEEDED); if(next.compareTo(limit)==0)c.markExhausted(); } var files=req.evidenceFileIds()==null?List.<UUID>of():req.evidenceFileIds().stream().distinct().toList(); gateway.validateBillingEvidenceFiles(d.getProjectId(),files); var r=records.save(BillingRecord.create(d,d.getProjectId(),req.externalInvoiceNumber(),d.getDraftSubtotal(),d.getDraftTaxAmount(),d.getDraftTotalAmount(),req.issuedDate(),req.dueDate(),req.correctionNote(),actor,now())); billingEvidence.saveAll(files.stream().map(f->BillingEvidence.create(r,f)).toList()); return new BillingRecordView(r.getBillingRecordId(),id,r.getExternalInvoiceNumber(),r.getBilledSubtotal(),r.getBilledTaxAmount(),r.getBilledTotalAmount(),r.getIssuedDate()); }
 public AmountValidation validateAmount(UUID agreementItemId,UUID actor){ var a=item(agreementItemId); gateway.assertProjectAccess(actor,a.projectId()); var c=candidates.findByAgreementItemId(agreementItemId); var issued=c.map(x->invoiceItems.sumIssuedByCandidateId(x.getBillingCandidateId())).orElse(BigDecimal.ZERO.setScale(2)); var remaining=a.agreedAmount().subtract(issued); return new AmountValidation(agreementItemId,a.agreedAmount(),issued,remaining,remaining.signum()<0); }
 public byte[] pdf(UUID id,UUID actor){ return pdfRenderer.render(getInvoice(id,actor)); }
 private void validateLines(UUID project,List<InvoiceLineInput> lines,List<BillingCandidate> locked){ if(lines.stream().map(InvoiceLineInput::billingCandidateId).distinct().count()!=lines.size()) throw new BusinessException(GlobalErrorCode.INVALID_INPUT,"청구 후보가 중복되었습니다."); for(var x:lines){ var c=find(locked,x.billingCandidateId()); if(!c.getProjectId().equals(project)||c.getEligibilityStatus()!=BillingEligibilityStatus.ELIGIBLE) throw new BusinessException(BillingErrorCode.CANDIDATE_NOT_FOUND); var a=item(c.getAgreementItemId()); var issued=invoiceItems.sumIssuedByCandidateId(c.getBillingCandidateId()); if(issued.add(money(x.amount())).compareTo(candidateLimit(c,a))>0) throw new BusinessException(BillingErrorCode.AMOUNT_EXCEEDED); } }
 private List<BillingCandidate> lockCandidates(List<InvoiceLineInput> x){ var ids=x.stream().map(InvoiceLineInput::billingCandidateId).toList(); var result=candidates.findWithLockByBillingCandidateIdIn(ids); if(result.size()!=ids.size()) throw new BusinessException(BillingErrorCode.CANDIDATE_NOT_FOUND); return result; }
 private BillingCandidate find(List<BillingCandidate>x,UUID id){return x.stream().filter(c->c.getBillingCandidateId().equals(id)).findFirst().orElseThrow(()->new BusinessException(BillingErrorCode.CANDIDATE_NOT_FOUND));}
 private CandidateView candidateView(BillingCandidate c,AgreementItemSnapshot a){ var issued=invoiceItems.sumIssuedByCandidateId(c.getBillingCandidateId()); return new CandidateView(c.getBillingCandidateId(),c.getProjectId(),c.getAgreementItemId(),c.getBillingRatio(),c.getEligibilityStatus(),a.agreedAmount(),issued,candidateLimit(c,a).subtract(issued)); }
 private BigDecimal candidateLimit(BillingCandidate c,AgreementItemSnapshot a){return a.agreedAmount().multiply(c.getBillingRatio()).divide(new BigDecimal("100"),2,RoundingMode.HALF_UP);}
 private ExecutionView view(Execution e){return new ExecutionView(e.getExecutionId(),e.getAgreementItemId(),e.getExecutionStatus(),e.getAuthorizedAt(),e.getCompletedDate(),e.getActualScheduleImpact(),efforts.findByExecutionExecutionId(e.getExecutionId()).stream().map(x->new EffortView(x.getActualEffortId(),x.getJobRoleId(),x.getActualMd(),x.getActualInternalRate(),x.getEffortNote())).toList());}
 private InvoiceView invoiceView(InvoiceDraft d){return invoiceView(d,invoiceItems.findByInvoiceDraftInvoiceDraftId(d.getInvoiceDraftId()),records.findByInvoiceDraftInvoiceDraftId(d.getInvoiceDraftId()).isPresent()?InvoiceStatus.ISSUED:InvoiceStatus.DRAFT);}
 private InvoiceView invoiceView(InvoiceDraft d,List<InvoiceItem> x,InvoiceStatus s){return new InvoiceView(d.getInvoiceDraftId(),d.getProjectId(),s,d.getDescription(),d.getDraftSubtotal(),d.getDraftTaxAmount(),d.getDraftTotalAmount(),d.getBillingDate(),d.getDraftDueDate(),x.stream().map(i->new InvoiceLineView(i.getInvoiceItemId(),i.getBillingCandidate().getBillingCandidateId(),i.getBilledAmount())).toList());}
 private Execution execution(UUID id){return executions.findById(id).orElseThrow(()->new BusinessException(BillingErrorCode.EXECUTION_NOT_FOUND));} private Execution lockExecution(UUID id){return executions.findWithLockByExecutionId(id).orElseThrow(()->new BusinessException(BillingErrorCode.EXECUTION_NOT_FOUND));}
 private InvoiceDraft draft(UUID id){return drafts.findById(id).orElseThrow(()->new BusinessException(BillingErrorCode.INVOICE_NOT_FOUND));} private AgreementItemSnapshot item(UUID id){return gateway.getAgreementItem(id);} private void access(Execution e,UUID actor){gateway.assertProjectAccess(actor,item(e.getAgreementItemId()).projectId());}
 private boolean accepted(UUID e){return acceptances.findFirstByExecutionExecutionIdOrderByAcceptanceConfirmedAtDesc(e).map(x->x.getAcceptanceStatus()==AcceptanceStatus.APPROVED).orElse(false);} private BigDecimal sum(List<InvoiceLineInput>x){return x.stream().map(InvoiceLineInput::amount).map(this::money).reduce(BigDecimal.ZERO.setScale(2),BigDecimal::add);} private BigDecimal money(BigDecimal x){return x.setScale(2,RoundingMode.UNNECESSARY);} private BigDecimal moneyNullable(BigDecimal x){return x==null?null:money(x);} private BigDecimal md(BigDecimal x){return x.setScale(2,RoundingMode.UNNECESSARY);} private OffsetDateTime now(){return OffsetDateTime.now(clock);}
}
