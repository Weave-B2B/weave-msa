package com.weave.integration.change;

import com.weave.common.dto.AuditRecord;
import com.weave.common.facade.CommonFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class FacadeScopeIdentityGatewayTest {
    private final CommonFacade common = mock(CommonFacade.class);
    private final FacadeScopeIdentityGateway gateway = new FacadeScopeIdentityGateway(common);

    @Test
    void auditMappingPreservesNullableValuesActorAndOccurrenceTime() {
        var before = new LinkedHashMap<String, Object>();
        before.put("judgmentReason", null);
        var input = new com.weave.scope.integration.ScopeIdentityGateway.AuditRecord(
                UUID.randomUUID(), UUID.randomUUID(), "PM_JUDGMENT", UUID.randomUUID(), "CREATE",
                UUID.randomUUID(), before, Map.of("scopeStatus", "OUT_OF_SCOPE"), null, OffsetDateTime.now());

        gateway.recordAudit(input);

        var captured = ArgumentCaptor.forClass(AuditRecord.class);
        verify(common).recordAudit(captured.capture());
        var result = captured.getValue();
        assertThat(result).isEqualTo(new AuditRecord(input.companyId(), input.projectId(), input.targetType(),
                input.targetId(), input.action(), input.changedBy(), input.before(), input.after(),
                input.reason(), input.occurredAt()));
        assertThat(result.before()).containsEntry("judgmentReason", null);
    }

    @Test
    void auditFailureIsPropagatedSynchronously() {
        var failure = new IllegalStateException("audit unavailable");
        doThrow(failure).when(common).recordAudit(any());
        var input = new com.weave.scope.integration.ScopeIdentityGateway.AuditRecord(
                UUID.randomUUID(), UUID.randomUUID(), "ITEM_EVIDENCE", UUID.randomUUID(), "CREATE",
                UUID.randomUUID(), Map.of(), Map.of(), null, OffsetDateTime.now());

        assertThatThrownBy(() -> gateway.recordAudit(input)).isSameAs(failure);
    }

    @Test
    void deniedAccessRemainsDenied() {
        var actor = UUID.randomUUID();
        var project = UUID.randomUUID();
        var denied = new BusinessException(GlobalErrorCode.FORBIDDEN);
        doThrow(denied).when(common).assertProjectAccess(actor, project);
        assertThatThrownBy(() -> gateway.assertProjectAccess(actor, project)).isSameAs(denied);
    }
}
