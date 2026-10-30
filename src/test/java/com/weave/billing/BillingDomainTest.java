package com.weave.billing;
import static org.junit.jupiter.api.Assertions.*;
import com.weave.billing.domain.*;
import com.weave.billing.dto.BillingDtos.InvoiceView;
import com.weave.billing.service.InvoicePdfRenderer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;

class BillingDomainTest {
 @Test void 정상적인_실행_상태_전이를_허용한다(){assertTrue(ExecutionTransitions.allows(ExecutionStatus.NOT_STARTED,ExecutionStatus.IN_PROGRESS));assertTrue(ExecutionTransitions.allows(ExecutionStatus.IN_PROGRESS,ExecutionStatus.COMPLETED));}
 @Test void 완료와_취소_상태는_되돌릴_수_없다(){assertFalse(ExecutionTransitions.allows(ExecutionStatus.COMPLETED,ExecutionStatus.IN_PROGRESS));assertFalse(ExecutionTransitions.allows(ExecutionStatus.CANCELLED,ExecutionStatus.NOT_STARTED));}
 @Test void 청구서_PDF는_유효한_PDF_헤더와_종료표식을_갖는다(){var invoice=new InvoiceView(UUID.randomUUID(),UUID.randomUUID(),InvoiceStatus.DRAFT,"test",new BigDecimal("100.00"),new BigDecimal("10.00"),new BigDecimal("110.00"),null,null,List.of());byte[] pdf=new InvoicePdfRenderer().render(invoice);String value=new String(pdf,StandardCharsets.US_ASCII);assertTrue(value.startsWith("%PDF-1.4"));assertTrue(value.endsWith("%%EOF\n"));}
}
