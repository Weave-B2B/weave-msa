package com.weave.project.integration;

import com.weave.global.exception.BusinessException;
import com.weave.project.exception.ProjectErrorCode;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Fallback;

@Component
@Fallback
public class NotConnectedProjectChangeRequestGateway implements ProjectChangeRequestGateway {
    private BusinessException unavailable() { return new BusinessException(ProjectErrorCode.EXTERNAL_NOT_CONNECTED); }
    public Map<UUID,ChangeRequestCount> countChangeRequests(Collection<UUID> a) { throw unavailable(); }
    public long countReanalysisTargets(UUID a) { throw unavailable(); }
    public void notifyBaselineChanged(BaselineChangeNotice a) { throw unavailable(); }
    public Set<UUID> baselinesUsedAsEvidence(Collection<UUID> a) { throw unavailable(); }
}
