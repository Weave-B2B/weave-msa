package com.weave.integration.change;

import com.weave.global.util.BusinessTime;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.ProcessingStatus;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.run.integration.RunProjectGateway;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 루트 앱 전용 연결 구현. 독립 변경 처리 모듈에는 포함하지 않는다.
 * 현재 일정 자료 조회는 원본 #113의 ProjectFacade와 같은 조건으로 수행한다.
 * 프로젝트 담당이 공개 계약을 반영하면 해당 조회도 Facade/API 위임으로 교체한다.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FacadeRunProjectGateway implements RunProjectGateway {
    private final ProjectFacade projectFacade;
    private final DocumentVersionRepository documentVersions;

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
        var current = documentVersions.findImpactWorkbooks(projectId, DocumentType.IMPACT_WORKBOOK,
                DocumentApprovalStatus.APPROVED, ProcessingStatus.STORED, BusinessTime.today(),
                PageRequest.of(0, 1));
        return current.isEmpty() ? Optional.empty() : Optional.of(new WorkbookReference(
                current.getFirst().getDocumentVersionId(), current.getFirst().getFileObject().getSha256()));
    }

    @Override
    public void assertImpactWorkbookCurrent(UUID projectId, UUID documentVersionId, String sha256) {
        projectFacade.assertImpactWorkbookCurrent(projectId, documentVersionId, sha256);
    }
}
