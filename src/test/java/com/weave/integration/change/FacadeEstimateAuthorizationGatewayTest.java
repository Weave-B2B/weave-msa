package com.weave.integration.change;

import com.weave.common.dto.ChangeRequestAction;
import com.weave.common.facade.CommonFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class FacadeEstimateAuthorizationGatewayTest {
    @ParameterizedTest
    @ValueSource(strings = {"read", "analyze", "access", "approve"})
    void deniedPermissionKeepsTheOriginalException(String permission) {
        var common = mock(CommonFacade.class);
        var gateway = new FacadeEstimateAuthorizationGateway(common);
        var actor = UUID.randomUUID();
        var project = UUID.randomUUID();
        var denied = new BusinessException(GlobalErrorCode.FORBIDDEN);

        switch (permission) {
            case "read" -> doThrow(denied).when(common).assertChangeRequestPermission(actor, project, ChangeRequestAction.READ);
            case "analyze" -> doThrow(denied).when(common).assertChangeRequestPermission(actor, project, ChangeRequestAction.ANALYZE);
            case "access" -> doThrow(denied).when(common).assertProjectAccess(actor, project);
            case "approve" -> doThrow(denied).when(common).assertCanApprove(actor, project);
        }
        assertThatThrownBy(() -> {
            switch (permission) {
                case "read" -> gateway.assertCanReadChangeRequest(actor, project);
                case "analyze" -> gateway.assertCanAnalyzeChangeRequest(actor, project);
                case "access" -> gateway.assertProjectAccess(actor, project);
                case "approve" -> gateway.assertCanApprove(actor, project);
            }
        }).isSameAs(denied);
    }
}
