package com.weave.billing;
import static com.weave.billing.dto.BillingDtos.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.weave.billing.domain.*;
import com.weave.billing.dto.AgreementItemSnapshot;
import com.weave.billing.entity.*;
import com.weave.billing.exception.BillingErrorCode;
import com.weave.billing.integration.BillingExternalGateway;
import com.weave.billing.repository.*;
import com.weave.billing.service.*;
import com.weave.global.exception.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;

class BillingServiceTest {
 ExecutionRepository executions=mock(ExecutionRepository.class); ActualEffortRepository efforts=mock(ActualEffortRepository.class);
 AcceptanceRecordRepository acceptances=mock(AcceptanceRecordRepository.class); AcceptanceEvidenceRepository acceptanceEvidence=mock(AcceptanceEvidenceRepository.class);
 BillingConditionRepository conditions=mock(BillingConditionRepository.class);
 BillingCandidateRepository candidates=mock(BillingCandidateRepository.class); InvoiceDraftRepository drafts=mock(InvoiceDraftRepository.class);
 InvoiceItemRepository items=mock(InvoiceItemRepository.class); BillingRecordRepository records=mock(BillingRecordRepository.class);
 BillingEvidenceRepository evidence=mock(BillingEvidenceRepository.class); ExecutionStatusHistoryRepository histories=mock(ExecutionStatusHistoryRepository.class);
 BillingExternalGateway gateway=mock(BillingExternalGateway.class); BillingService service;
 UUID actor=UUID.randomUUID(),project=UUID.randomUUID(),agreementItem=UUID.randomUUID();
 AgreementItemSnapshot snapshot(){return new AgreementItemSnapshot(agreementItem,UUID.randomUUID(),project,new BigDecimal("100.00"),"KRW","PAID",true,true,true,true);}
 @BeforeEach void setup(){service=new BillingService(executions,efforts,acceptances,acceptanceEvidence,conditions,candidates,drafts,items,records,evidence,histories,gateway,Clock.systemUTC(),new InvoicePdfRenderer());when(gateway.getAgreementItem(agreementItem)).thenReturn(snapshot());}
 @Test void 승인된_합의항목은_실행할_수_있다(){var result=service.executionEligibility(agreementItem,actor);assertTrue(result.executable());assertTrue(result.blockers().isEmpty());}
 @Test void 완료와_검수가_필수인_합의는_조건_충족_전_청구할_수_없다(){when(executions.findByAgreementItemId(agreementItem)).thenReturn(Optional.empty());when(conditions.findByChangeAgreementId(any())).thenReturn(List.of());var result=service.billingEligibility(agreementItem,actor);assertFalse(result.eligible());assertTrue(result.blockers().contains("EXECUTION_COMPLETION_REQUIRED"));assertTrue(result.blockers().contains("ACCEPTANCE_REQUIRED"));}
 @Test void 무상_합의는_청구_후보가_될_수_없다(){var free=new AgreementItemSnapshot(agreementItem,UUID.randomUUID(),project,BigDecimal.ZERO,"KRW","FREE",false,false,true,true);when(gateway.getAgreementItem(agreementItem)).thenReturn(free);when(conditions.findByChangeAgreementId(any())).thenReturn(List.of());var result=service.billingEligibility(agreementItem,actor);assertFalse(result.eligible());assertTrue(result.blockers().contains("PAID_AGREEMENT_REQUIRED"));}
 @Test void 프로젝트_권한이_없으면_실행가능여부도_조회할_수_없다(){doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(gateway).assertProjectAccess(actor,project);assertEquals(GlobalErrorCode.FORBIDDEN,assertThrows(BusinessException.class,()->service.executionEligibility(agreementItem,actor)).getErrorCode());}
 @Test void 동일_외부번호나_초안은_중복발행할_수_없다(){UUID draftId=UUID.randomUUID();InvoiceDraft draft=mock(InvoiceDraft.class);when(draft.getProjectId()).thenReturn(project);when(drafts.findWithLockByInvoiceDraftId(draftId)).thenReturn(Optional.of(draft));when(records.existsByExternalInvoiceNumber("INV-1")).thenReturn(true);var request=new IssueInvoice("INV-1",LocalDate.now(),null,null,List.of());assertEquals(BillingErrorCode.DUPLICATE_ISSUE,assertThrows(BusinessException.class,()->service.issue(draftId,request,actor)).getErrorCode());}
 @Test void 후보한도를_초과한_청구서_초안은_거절한다(){UUID candidateId=UUID.randomUUID();BillingCandidate c=mock(BillingCandidate.class);when(c.getBillingCandidateId()).thenReturn(candidateId);when(c.getAgreementItemId()).thenReturn(agreementItem);when(c.getProjectId()).thenReturn(project);when(c.getEligibilityStatus()).thenReturn(BillingEligibilityStatus.ELIGIBLE);when(c.getBillingRatio()).thenReturn(new BigDecimal("50.00"));when(candidates.findWithLockByBillingCandidateIdIn(List.of(candidateId))).thenReturn(List.of(c));when(items.sumIssuedByCandidateId(candidateId)).thenReturn(new BigDecimal("10.00"));var request=new InvoiceCreate(project,null,List.of(new InvoiceLineInput(candidateId,new BigDecimal("41.00"))),BigDecimal.ZERO,null,null);assertEquals(BillingErrorCode.AMOUNT_EXCEEDED,assertThrows(BusinessException.class,()->service.createInvoice(request,actor)).getErrorCode());}
 @Test void 충족된_청구조건을_대기로_되돌릴_수_없다(){UUID conditionId=UUID.randomUUID(),agreementId=UUID.randomUUID();BillingCondition condition=mock(BillingCondition.class);when(condition.getChangeAgreementId()).thenReturn(agreementId);when(condition.getConditionStatus()).thenReturn(BillingConditionStatus.SATISFIED);when(conditions.findWithLockByBillingConditionId(conditionId)).thenReturn(Optional.of(condition));when(gateway.getAgreementProjectId(agreementId)).thenReturn(project);var request=new ConditionStatusChange(BillingConditionStatus.PENDING,"되돌리기");assertEquals(BillingErrorCode.INVALID_STATUS_TRANSITION,assertThrows(BusinessException.class,()->service.changeConditionStatus(conditionId,request,actor)).getErrorCode());verify(gateway).assertCanIssueInvoice(actor,project);}
}
