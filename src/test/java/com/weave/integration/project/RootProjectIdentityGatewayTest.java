package com.weave.integration.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import com.weave.common.dto.MemberSummary;
import com.weave.common.facade.CommonFacade;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RootProjectIdentityGatewayTest {
    @Test
    void convertsMemberSummariesAndDelegates() {
        CommonFacade facade = mock(CommonFacade.class);
        UUID project = UUID.randomUUID();
        when(facade.getProjectManagers(List.of(project))).thenReturn(java.util.Map.of(project,
                List.of(new MemberSummary(UUID.randomUUID(), "PM", "pm@example.com"))));
        var result = new RootProjectIdentityGateway(facade).getProjectManagers(List.of(project));
        assertEquals("PM", result.get(project).get(0).memberName());
        verify(facade).getProjectManagers(List.of(project));
    }
}
