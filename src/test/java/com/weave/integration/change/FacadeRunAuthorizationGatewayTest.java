package com.weave.integration.change;

import com.weave.common.facade.CommonFacade;
import com.weave.common.dto.ChangeRequestAction;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class FacadeRunAuthorizationGatewayTest {
    private final CommonFacade common = mock(CommonFacade.class);
    private final FacadeRunAuthorizationGateway gateway = new FacadeRunAuthorizationGateway(common);
    private final UUID actor = UUID.randomUUID();
    private final UUID project = UUID.randomUUID();

    @Test
    void deniedProjectAccessIsNotSwallowed() {
        var denied = new BusinessException(GlobalErrorCode.FORBIDDEN);
        doThrow(denied).when(common).assertProjectAccess(actor, project);

        assertThatThrownBy(() -> gateway.assertProjectAccess(actor, project)).isSameAs(denied);
        verify(common).assertProjectAccess(actor, project);
    }

    @Test
    void approvalUsesApprovalPermissionRatherThanMembershipOnly() {
        gateway.assertCanApprove(actor, project);

        verify(common).assertCanApprove(actor, project);
    }

    @Test
    void deniedApprovalIsNotSwallowed() {
        var denied = new BusinessException(GlobalErrorCode.FORBIDDEN);
        doThrow(denied).when(common).assertCanApprove(actor, project);

        assertThatThrownBy(() -> gateway.assertCanApprove(actor, project)).isSameAs(denied);
    }

    @Test
    void readUsesChangeRequestPermission() {
        gateway.assertCanReadChangeRequest(actor, project);

        verify(common).assertChangeRequestPermission(actor, project, ChangeRequestAction.READ);
    }

    @Test
    void deniedReadIsNotSwallowed() {
        var denied = new BusinessException(GlobalErrorCode.FORBIDDEN);
        doThrow(denied).when(common).assertChangeRequestPermission(actor, project, ChangeRequestAction.READ);

        assertThatThrownBy(() -> gateway.assertCanReadChangeRequest(actor, project)).isSameAs(denied);
    }

    @Test
    void analyzeUsesAnalyzePermissionAndPropagatesDenial() {
        var denied = new BusinessException(GlobalErrorCode.FORBIDDEN);
        doThrow(denied).when(common).assertChangeRequestPermission(actor, project, ChangeRequestAction.ANALYZE);

        assertThatThrownBy(() -> gateway.assertCanAnalyzeChangeRequest(actor, project)).isSameAs(denied);
        verify(common).assertChangeRequestPermission(actor, project, ChangeRequestAction.ANALYZE);
    }
}
