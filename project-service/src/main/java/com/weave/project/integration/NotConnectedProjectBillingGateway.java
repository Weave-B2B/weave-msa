package com.weave.project.integration;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Fallback;

/**
 * 청구 연결이 없는 루트 앱에서도 미청구 카드 하나 때문에 A-03 전체가 실패하지 않도록 빈 결과를 반환한다.
 * 루트 앱은 청구를 의존하지 않아 연결 구현을 둘 수 없다.
 */
@Component
@Fallback
public class NotConnectedProjectBillingGateway implements ProjectBillingGateway {
    @Override
    public Map<UUID, List<UnbilledSummary>> getProjectUnbilledSummaries(List<UUID> projectIds) {
        return Map.of();
    }
}
