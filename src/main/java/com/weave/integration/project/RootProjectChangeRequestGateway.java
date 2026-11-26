package com.weave.integration.project;

import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.project.integration.ProjectChangeRequestGateway;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
@RequiredArgsConstructor
public class RootProjectChangeRequestGateway implements ProjectChangeRequestGateway {
    private final ChangeRequestFacade changeRequestFacade;
    public Map<UUID,ChangeRequestCount> countChangeRequests(Collection<UUID> ids) {
        Map<UUID, com.weave.changerequest.dto.ChangeRequestCount> source = changeRequestFacade.countChangeRequests(ids);
        Map<UUID,ChangeRequestCount> result = new LinkedHashMap<>();
        source.forEach((id, c) -> result.put(id, new ChangeRequestCount(c.openCount(), c.totalCount())));
        return result;
    }
    public long countReanalysisTargets(UUID baselineId) { return changeRequestFacade.countReanalysisTargets(baselineId); }
    /** 루트에서는 이벤트 브리지가 같은 프로세스로 전달하므로 중복 표시하지 않는다. */
    public void notifyBaselineChanged(BaselineChangeNotice notice) { }
}
