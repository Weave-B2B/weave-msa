package com.weave.integration.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import com.weave.changerequest.facade.ChangeRequestFacade;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RootProjectChangeRequestGatewayTest {
    @Test
    void convertsCountsAndDelegates() {
        ChangeRequestFacade facade = mock(ChangeRequestFacade.class);
        UUID project = UUID.randomUUID();
        when(facade.countChangeRequests(List.of(project))).thenReturn(java.util.Map.of(project,
                new com.weave.changerequest.dto.ChangeRequestCount(2, 5)));
        var result = new RootProjectChangeRequestGateway(facade).countChangeRequests(List.of(project));
        assertEquals(2, result.get(project).openCount());
        assertEquals(5, result.get(project).totalCount());
        verify(facade).countChangeRequests(List.of(project));
    }

    @Test
    void notifyBaselineChangedDoesNothing() {
        ChangeRequestFacade facade = mock(ChangeRequestFacade.class);
        new RootProjectChangeRequestGateway(facade).notifyBaselineChanged(
                new com.weave.project.integration.ProjectChangeRequestGateway.BaselineChangeNotice(
                        UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 2, UUID.randomUUID(),
                        java.time.OffsetDateTime.now()));
        verifyNoInteractions(facade);
    }
}
