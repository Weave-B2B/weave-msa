package com.weave.billing;
import static org.assertj.core.api.Assertions.*;
import com.weave.billing.entity.SettlementPlan;
import com.weave.billing.repository.SettlementPlanRepository;
import com.weave.billing.dto.SettlementDtos.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
@DataJpaTest @AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named="WEAVE_DB_TEST",matches="true")
class SettlementPlanPersistenceTest {
 @Autowired SettlementPlanRepository repo; @Autowired TestEntityManager em;
 @Test void rowsAndReceiptAuditSurviveDatabaseReload(){var actor=UUID.randomUUID(); var project=UUID.randomUUID();
  var invoice=UUID.randomUUID();var plan=SettlementPlan.create(project);var row=new Row(UUID.randomUUID(),"1차","착수금","계약 30%",new BigDecimal("18000000"),LocalDate.of(2026,11,1),invoice);
  plan.save("a".repeat(64),List.of(row),actor,OffsetDateTime.now());plan.receive(new ReceiptRecord(invoice,LocalDate.of(2026,11,2),"입금 명세 확인",actor),actor,OffsetDateTime.now());repo.saveAndFlush(plan);em.clear();
  var stored=repo.findById(plan.getProjectId()).orElseThrow();assertThat(stored.getRevision()).isEqualTo(2);assertThat(stored.getRows()).containsExactly(row);assertThat(stored.getReceipts().getFirst().actor()).isEqualTo(actor);assertThat(stored.getReceipts().getFirst().receivedAt()).isEqualTo(LocalDate.of(2026,11,2));
 }
}
