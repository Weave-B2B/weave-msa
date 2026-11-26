package com.weave.integration.change;

import com.weave.project.facade.ProjectFacade;
import com.weave.run.integration.RunProjectGateway;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Primary;

/**
 * 루트 앱 전용 연결 구현. 독립 변경 처리 모듈에는 포함하지 않는다.
 */
@Component
@Primary
@RequiredArgsConstructor
public class FacadeRunProjectGateway implements RunProjectGateway {
    private final ProjectFacade projectFacade;

    @Override
    public Optional<RateCardView> findRateCardById(UUID projectId, UUID rateCardVersionId) {
        return projectFacade.findRateCardById(projectId, rateCardVersionId)
                .map(card -> new RateCardView(card.rateCardVersionId(), card.rateEffectiveDate()));
    }

    @Override
    public Optional<RateCardView> findCurrentRateCard(UUID projectId) {
        return projectFacade.findCurrentRateCard(projectId)
                .map(card -> new RateCardView(card.rateCardVersionId(), card.rateEffectiveDate()));
    }

    @Override
    public Optional<WorkbookReference> findCurrentImpactWorkbook(UUID projectId) {
        return projectFacade.findCurrentImpactWorkbook(projectId)
                .map(ref -> new WorkbookReference(ref.documentVersionId(), ref.sha256()));
    }

    @Override
    public void assertImpactWorkbookCurrent(UUID projectId, UUID documentVersionId, String sha256) {
        projectFacade.assertImpactWorkbookCurrent(projectId, documentVersionId, sha256);
    }
}
