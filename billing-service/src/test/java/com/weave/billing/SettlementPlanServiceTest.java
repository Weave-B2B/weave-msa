package com.weave.billing;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.weave.billing.dto.SettlementDtos.*;
import com.weave.billing.dto.BillingDtos.*;
import com.weave.billing.domain.InvoiceStatus;
import com.weave.billing.entity.SettlementPlan;
import com.weave.billing.repository.SettlementPlanRepository;
import com.weave.billing.service.*;
import com.weave.billing.integration.BillingExternalGateway;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
class SettlementPlanServiceTest {
 final UUID project=UUID.randomUUID(),actor=UUID.randomUUID(),invoiceId=UUID.randomUUID();
 final SettlementPlanRepository repo=mock(SettlementPlanRepository.class);final BillingExternalGateway gateway=mock(BillingExternalGateway.class);final BillingService billing=mock(BillingService.class); final org.springframework.jdbc.core.JdbcTemplate jdbc=mock(org.springframework.jdbc.core.JdbcTemplate.class);
 final SettlementPlanService service=new SettlementPlanService(repo,gateway,billing,jdbc);
 @BeforeEach void setup(){when(gateway.financialContext(project)).thenReturn(new BillingExternalGateway.FinancialContext(new BigDecimal("1000000"),"KRW"));when(gateway.financialBasis(project)).thenReturn(Optional.empty());when(repo.findById(project)).thenReturn(Optional.empty());when(gateway.listFinalizedAmounts(project)).thenReturn(List.of());when(billing.listInvoices(project,actor)).thenReturn(List.of());when(repo.saveAndFlush(any())).thenAnswer(i->i.getArgument(0));}
 Row row(String amount,UUID invoice){return new Row(UUID.randomUUID(),"1차","착수금","계약 기준",new BigDecimal(amount),LocalDate.of(2026,11,1),invoice);}
 @Test void noPlanIsUnknownNotZero(){var v=service.get(project,actor);assertThat(v.rows()).isEmpty();assertThat(v.targetAmount()).isEqualByComparingTo("1000000");assertThat(v.plannedBilling()).isNull();assertThat(v.issuedAmount()).isNull();}
 @Test void mismatchPreservesPlanAndWithholdsForecast(){var before=service.get(project,actor);var v=service.save(project,new Save(0L,before.contextHash(),List.of(row("900000",null))),actor);assertThat(v.difference()).isEqualByComparingTo("-100000");assertThat(v.plannedBilling()).isNull();assertThat(v.rows()).hasSize(1);}
 @Test void matchedPlanHasForecast(){var v=service.save(project,new Save(0L,service.get(project,actor).contextHash(),List.of(row("1000000",null))),actor);assertThat(v.difference()).isZero();assertThat(v.plannedBilling()).isEqualByComparingTo("1000000");}
 @Test void staleRevisionAndContractFingerprintAreRejected(){String hash=service.get(project,actor).contextHash();assertThatThrownBy(()->service.save(project,new Save(1L,hash,List.of(row("1000000",null))),actor)).hasMessageContaining("변경");assertThatThrownBy(()->service.save(project,new Save(0L,"old",List.of(row("1000000",null))),actor)).hasMessageContaining("변경");verify(repo,never()).saveAndFlush(any());}
 @Test void duplicateInvoiceAndForeignInvoiceAreRejected(){String hash=service.get(project,actor).contextHash();assertThatThrownBy(()->service.save(project,new Save(0L,hash,List.of(row("1000000",invoiceId))),actor)).hasMessageContaining("프로젝트");}
 @Test void finalizedChangesWithoutConfirmedBasisAreNotAddedTwice(){when(gateway.listFinalizedAmounts(project)).thenReturn(List.of(new BillingExternalGateway.FinalizedAmount(UUID.randomUUID(),new BigDecimal("200000"),"KRW",OffsetDateTime.now())));var v=service.get(project,actor);assertThat(v.targetAmount()).isNull();}
 @Test void invoiceIssueIsNotReceipt(){var invoice=new InvoiceView(invoiceId,project,InvoiceStatus.ISSUED,"청구",new BigDecimal("1000000"),new BigDecimal("100000"),new BigDecimal("1100000"),null,null,List.of());when(billing.listInvoices(project,actor)).thenReturn(List.of(invoice));var view=service.save(project,new Save(0L,service.get(project,actor).contextHash(),List.of(row("1000000",invoiceId))),actor);assertThat(view.issuedAmount()).isEqualByComparingTo("1000000");assertThat(view.awaitingReceipt()).isEqualByComparingTo("1000000");assertThat(view.receipts()).isEmpty();}
 @Test void receiptsRequirePermissionAndIssuedInvoice(){var plan=SettlementPlan.create(project);plan.save(service.get(project,actor).contextHash(),List.of(row("1000000",invoiceId)),actor,OffsetDateTime.now());when(repo.findById(project)).thenReturn(Optional.of(plan));assertThatThrownBy(()->service.receive(project,new Receipt(1L,invoiceId,LocalDate.of(2026,11,1),"실제 입금 확인"),actor)).hasMessageContaining("발행");verify(gateway).assertCanApprove(actor,project);}
}
