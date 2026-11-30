package com.weave.agreement;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.agreement.domain.ChargeType;
import com.weave.agreement.domain.CommercialDecision;
import com.weave.agreement.domain.CustomerResponseStatus;
import com.weave.agreement.domain.DeliveryChannel;
import com.weave.agreement.dto.AgreementDtos.*;
import com.weave.agreement.dto.AgreementView;
import com.weave.agreement.entity.*;
import com.weave.agreement.exception.AgreementErrorCode;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.agreement.repository.*;
import com.weave.agreement.service.AgreementService;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.estimate.dto.InternalApprovalView;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.exception.BusinessException;
import com.weave.scope.dto.ConfirmedJudgmentView;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.facade.ScopeFacade;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * E 고객 협의 및 최종 합의 도메인의 실제 DB(PostgreSQL) 영속화 및 트랜잭션 무결성 검증 테스트.
 * - 협의안 버전 생성, 초안 수정, 전달 동결, 고객 응답, 최종 합의 확정, A파트 기준선 연동 전 과정을 실제 DB 레벨에서 검증한다.
 * - WEAVE_DB_TEST=true 일 때 실행된다.
 */
@DataJpaTest
@org.springframework.test.context.ContextConfiguration(classes = ChangeServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({AgreementService.class, AgreementFacade.class, AgreementPersistenceIntegrationTest.Config.class})
class AgreementPersistenceIntegrationTest {

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(OffsetDateTime.parse("2026-11-13T10:00:00Z").toInstant(), ZoneOffset.UTC);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }
    }

    @Autowired
    private AgreementService agreementService;
    @Autowired
    private AgreementFacade agreementFacade;
    @Autowired
    private ProposalVersionRepository proposalRepository;
    @Autowired
    private DeliveryRecordRepository deliveryRepository;
    @Autowired
    private CustomerResponseRepository responseRepository;
    @Autowired
    private ResponseEvidenceRepository evidenceRepository;
    @Autowired
    private ChangeAgreementRepository agreementRepository;
    @Autowired
    private AgreementItemRepository agreementItemRepository;

    @MockitoBean
    private ChangeRequestFacade changeRequestFacade;
    @MockitoBean
    private EstimateFacade estimateFacade;
    @MockitoBean
    private ChangeProjectGateway changeProjectGateway;
    @MockitoBean
    private ChangeIdentityGateway changeIdentityGateway;
    @MockitoBean
    private AiAnalysisFacade aiAnalysisFacade;
    @MockitoBean
    private ScopeFacade scopeFacade;
    @Autowired
    private ApplicationEventPublisher events;

    private final UUID actorId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID companyId = UUID.randomUUID();
    private final UUID reviewVersionId = UUID.randomUUID();
    private final UUID baselineId = UUID.randomUUID();
    private final UUID changeRequestId = UUID.randomUUID();
    private final UUID internalApprovalId = UUID.randomUUID();

    private final UUID defaultItemId = UUID.randomUUID();
    private final UUID defaultStableKey = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        given(changeRequestFacade.getReviewContext(reviewVersionId))
                .willReturn(new ReviewContext(reviewVersionId, projectId, baselineId,
                        OffsetDateTime.parse("2026-11-13T09:00:00Z"), changeRequestId, 1, true));
        given(changeProjectGateway.findMembershipContext(projectId))
                .willReturn(Optional.of(new ChangeProjectGateway.ProjectMembershipContext(projectId, companyId)));
        given(changeProjectGateway.createBaselineFromAgreement(any())).willAnswer(invocation -> {
            ChangeProjectGateway.AgreementBaselineCommand command = invocation.getArgument(0);
            UUID newBaselineId = UUID.randomUUID();
            OffsetDateTime changedAt = OffsetDateTime.parse("2026-11-13T10:00:00Z");
            events.publishEvent(new ChangeProjectGateway.BaselineChangedEvent(command.projectId(),
                    command.previousBaselineId(), newBaselineId, 2, command.requestedBy(), changedAt));
            return new ChangeProjectGateway.BaselineCreationResult(newBaselineId, 2,
                    command.previousBaselineId(), command.agreementDocumentVersionId(), changedAt);
        });

        // 기본 검토 항목 및 C 판단
        given(changeRequestFacade.getReviewItems(reviewVersionId))
                .willReturn(new ReviewItemsResponse(reviewVersionId, changeRequestId, projectId, baselineId, List.of(),
                        List.of(new ReviewItemsResponse.Item(defaultItemId, defaultStableKey, "기본 항목",
                                "CHANGE", null, null, null, "CUSTOMER"))));
        given(scopeFacade.getConfirmedJudgments(reviewVersionId))
                .willReturn(List.of(new ConfirmedJudgmentView(defaultItemId, defaultStableKey, UUID.randomUUID(),
                        ScopeStatus.OUT_OF_SCOPE, "범위 밖 판단", null, OffsetDateTime.now())));
    }

    @Test
    @DisplayName("협의안 생성 및 초안 수정: DB에 정상 저장되고 전달 전 수정 시 해시가 갱신된다")
    void createAndModifyProposalDraft() {
        // 1. 협의안 초안 생성
        ProposalCreateRequest createReq = new ProposalCreateRequest(
                reviewVersionId, "초기 제안 문안입니다.", BigDecimal.valueOf(5000000), "KRW");
        ProposalResponse created = agreementService.createVersion(createReq, actorId);

        assertThat(created.proposalVersionId()).isNotNull();
        assertThat(created.versionNo()).isEqualTo(1);
        assertThat(created.proposedAmount()).isEqualByComparingTo(BigDecimal.valueOf(5000000));
        assertThat(created.frozenAt()).isNull();

        // DB 직접 조회 확인
        ProposalVersion entity = proposalRepository.findById(created.proposalVersionId()).orElseThrow();
        assertThat(entity.getProposalText()).isEqualTo("초기 제안 문안입니다.");
        String initialHash = entity.getProposalContentHash();
        assertThat(initialHash).isNotBlank();

        // 2. 이미 미동결 초안이 있는 상태에서 신규 버전 생성 시 409 발생
        assertThatThrownBy(() -> agreementService.createVersion(createReq, actorId))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", AgreementErrorCode.PROPOSAL_DRAFT_EXISTS);

        // 3. 초안 수정 (PATCH)
        ProposalUpdateRequest updateReq = new ProposalUpdateRequest(
                "수정된 제안 문안입니다.", BigDecimal.valueOf(5500000), "KRW");
        ProposalResponse updated = agreementService.updateDraft(created.proposalVersionId(), updateReq, actorId);

        assertThat(updated.proposalText()).isEqualTo("수정된 제안 문안입니다.");
        assertThat(updated.proposedAmount()).isEqualByComparingTo(BigDecimal.valueOf(5500000));

        ProposalVersion updatedEntity = proposalRepository.findById(created.proposalVersionId()).orElseThrow();
        assertThat(updatedEntity.getProposalText()).isEqualTo("수정된 제안 문안입니다.");
        assertThat(updatedEntity.getProposalContentHash()).isNotEqualTo(initialHash);
    }

    @Test
    @DisplayName("전달 기록 및 버전 동결: 승인 검증 통과 시 동결되며 이후 수정은 거부된다")
    void recordDeliveryAndFreezeProposal() {
        // 1. 협의안 생성
        ProposalResponse proposal = agreementService.createVersion(
                new ProposalCreateRequest(reviewVersionId, "납품 협의안", BigDecimal.valueOf(3000000), "KRW"),
                actorId);

        // 2. 전달 기록 (D 내부승인 검증 Mock 통과)
        given(estimateFacade.requireApproved(eq(internalApprovalId), eq(proposal.proposalVersionId()), eq(proposal.contentHash())))
                .willReturn(new InternalApprovalView(internalApprovalId, proposal.proposalVersionId(), "APPROVED"));

        DeliveryCreateRequest deliveryReq = new DeliveryCreateRequest(
                internalApprovalId, "client@example.com", DeliveryChannel.EMAIL,
                OffsetDateTime.parse("2026-11-13T10:30:00Z"), "고객 담당자 메일 발송 완료");
        DeliveryResponse delivery = agreementService.recordDelivery(proposal.proposalVersionId(), deliveryReq, actorId);

        assertThat(delivery.deliveryRecordId()).isNotNull();
        assertThat(delivery.proposalVersionId()).isEqualTo(proposal.proposalVersionId());
        assertThat(delivery.channel()).isEqualTo(DeliveryChannel.EMAIL);

        // DB 영속성 및 동결 확인
        DeliveryRecord deliveryRecord = deliveryRepository.findById(delivery.deliveryRecordId()).orElseThrow();
        assertThat(deliveryRecord.getDeliveryRecipient()).isEqualTo("client@example.com");

        ProposalVersion frozenProposal = proposalRepository.findById(proposal.proposalVersionId()).orElseThrow();
        assertThat(frozenProposal.getFrozenAt()).isNotNull();

        // 3. 전달 완료된 협의안 초안 수정 시도 시 거부
        assertThatThrownBy(() -> agreementService.updateDraft(
                proposal.proposalVersionId(),
                new ProposalUpdateRequest("전달 후 임의 수정 시도", BigDecimal.valueOf(1000000), "KRW"),
                actorId))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", AgreementErrorCode.PROPOSAL_ALREADY_DELIVERED);
    }

    @Test
    @DisplayName("고객 승인 및 최종 합의 원자적 확정: ChangeAgreement, AgreementItem 저장 및 신규 기준선(Baseline) 생성이 연동된다")
    void recordApprovedResponseAndFinalizeAgreement() {
        // 1. 2개 항목으로 구성된 검토 버전 세팅
        UUID requestItemId1 = UUID.randomUUID();
        UUID requestItemId2 = UUID.randomUUID();
        UUID stableKey1 = UUID.randomUUID();
        UUID stableKey2 = UUID.randomUUID();

        given(changeRequestFacade.getReviewItems(reviewVersionId))
                .willReturn(new ReviewItemsResponse(reviewVersionId, changeRequestId, projectId, baselineId, List.of(),
                        List.of(
                                new ReviewItemsResponse.Item(requestItemId1, stableKey1, "항목1", "CHANGE", null, null, null, "CUSTOMER"),
                                new ReviewItemsResponse.Item(requestItemId2, stableKey2, "항목2", "CHANGE", null, null, null, "CUSTOMER")
                        )));
        given(scopeFacade.getConfirmedJudgments(reviewVersionId))
                .willReturn(List.of(
                        new ConfirmedJudgmentView(requestItemId1, stableKey1, UUID.randomUUID(), ScopeStatus.OUT_OF_SCOPE, "판단1", null, OffsetDateTime.now()),
                        new ConfirmedJudgmentView(requestItemId2, stableKey2, UUID.randomUUID(), ScopeStatus.OUT_OF_SCOPE, "판단2", null, OffsetDateTime.now())
                ));

        // 협의안 생성 및 전달
        ProposalResponse proposal = agreementService.createVersion(
                new ProposalCreateRequest(reviewVersionId, "최종 합의 대상 안건", BigDecimal.valueOf(4000000), "KRW"),
                actorId);
        given(estimateFacade.requireApproved(any(), any(), any()))
                .willReturn(new InternalApprovalView(internalApprovalId, proposal.proposalVersionId(), "APPROVED"));

        DeliveryResponse delivery = agreementService.recordDelivery(
                proposal.proposalVersionId(),
                new DeliveryCreateRequest(internalApprovalId, "pm@client.com", DeliveryChannel.MEETING,
                        OffsetDateTime.parse("2026-11-13T11:00:00Z"), "대면 미팅 전달"),
                actorId);

        given(estimateFacade.get(internalApprovalId))
                .willReturn(new InternalApprovalView(internalApprovalId, proposal.proposalVersionId(), "APPROVED"));

        UUID evidenceFileId = UUID.randomUUID();
        UUID documentVersionId = UUID.randomUUID();

        // 2. 고객 승인 응답 생성 (총액 4,000,000 KRW = 항목1 2,500,000 + 항목2 1,500,000)
        // FinalAgreementInput(projectId, documentVersionId, baselineId, ...)
        FinalAgreementInput finalAgreement = new FinalAgreementInput(
                projectId, documentVersionId, baselineId, CommercialDecision.PAID,
                BigDecimal.valueOf(4000000), "KRW", true, true,
                List.of(
                        new AgreementItemInput(requestItemId1, "항목1 합의범위", BigDecimal.valueOf(2500000), ChargeType.PAID),
                        new AgreementItemInput(requestItemId2, "항목2 합의범위", BigDecimal.valueOf(1500000), ChargeType.PAID)
                ));

        CustomerResponseCreateRequest responseReq = new CustomerResponseCreateRequest(
                CustomerResponseStatus.APPROVED, "합의안 전체 승인합니다.", "홍길동", "고객사 PM",
                OffsetDateTime.parse("2026-11-13T11:30:00Z"), List.of(evidenceFileId), finalAgreement);

        CustomerResponseView responseView = agreementService.recordResponse(delivery.deliveryRecordId(), responseReq, actorId);

        assertThat(responseView.customerResponseId()).isNotNull();
        assertThat(responseView.status()).isEqualTo(CustomerResponseStatus.APPROVED);
        assertThat(responseView.finalAgreement()).isNotNull();
        assertThat(responseView.finalAgreement().agreedAmount()).isEqualByComparingTo(BigDecimal.valueOf(4000000));
        assertThat(responseView.finalAgreement().items()).hasSize(2);

        // DB 검증: ChangeAgreement & AgreementItem
        ChangeAgreement savedAgreement = agreementRepository.findById(responseView.finalAgreement().changeAgreementId()).orElseThrow();
        assertThat(savedAgreement.getAgreedAmount()).isEqualByComparingTo(BigDecimal.valueOf(4000000));
        assertThat(savedAgreement.getAgreementCommercialDecision()).isEqualTo(CommercialDecision.PAID);

        List<AgreementItem> savedItems = agreementItemRepository.findByChangeAgreementChangeAgreementId(savedAgreement.getChangeAgreementId());
        assertThat(savedItems).hasSize(2);
        assertThat(savedItems).extracting(AgreementItem::getStableItemKey).containsExactlyInAnyOrder(stableKey1, stableKey2);

        // 증빙 파일 검증
        List<ResponseEvidence> evidences = evidenceRepository.findByCustomerResponseCustomerResponseIdIn(List.of(responseView.customerResponseId()));
        assertThat(evidences).hasSize(1);
        assertThat(evidences.get(0).getFileObjectId()).isEqualTo(evidenceFileId);

        // A-18 신규 기준선 생성 Facade 호출 검증
        ArgumentCaptor<ChangeProjectGateway.AgreementBaselineCommand> baselineCaptor = ArgumentCaptor.forClass(ChangeProjectGateway.AgreementBaselineCommand.class);
        verify(changeProjectGateway).createBaselineFromAgreement(baselineCaptor.capture());
        ChangeProjectGateway.AgreementBaselineCommand baselineCmd = baselineCaptor.getValue();
        assertThat(baselineCmd.projectId()).isEqualTo(projectId);
        assertThat(baselineCmd.changeAgreementId()).isEqualTo(savedAgreement.getChangeAgreementId());
        assertThat(baselineCmd.agreementDocumentVersionId()).isEqualTo(documentVersionId);

        // 3. 동일 전달 건에 대한 중복 승인 응답 방지
        assertThatThrownBy(() -> agreementService.recordResponse(delivery.deliveryRecordId(), responseReq, actorId))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", AgreementErrorCode.RESPONSE_DUPLICATE);
    }

    @Test
    @DisplayName("중복 합의 방지: 동일 stableItemKey를 가진 항목이 이미 합의된 경우 중복 합의가 엄격히 차단된다")
    void preventDuplicateFinalizationByStableItemKey() {
        UUID existingStableKey = UUID.randomUUID();
        UUID requestItemId = UUID.randomUUID();

        // 1. 사전 합의 데이터 저장
        given(changeRequestFacade.getReviewItems(reviewVersionId))
                .willReturn(new ReviewItemsResponse(reviewVersionId, changeRequestId, projectId, baselineId, List.of(),
                        List.of(new ReviewItemsResponse.Item(requestItemId, existingStableKey, "항목", "CHANGE", null, null, null, "CUSTOMER"))));
        given(scopeFacade.getConfirmedJudgments(reviewVersionId))
                .willReturn(List.of(new ConfirmedJudgmentView(requestItemId, existingStableKey, UUID.randomUUID(),
                        ScopeStatus.OUT_OF_SCOPE, "판단", null, OffsetDateTime.now())));

        ProposalResponse p1 = agreementService.createVersion(
                new ProposalCreateRequest(reviewVersionId, "제안1", BigDecimal.valueOf(1000000), "KRW"), actorId);
        given(estimateFacade.requireApproved(any(), any(), any()))
                .willReturn(new InternalApprovalView(internalApprovalId, p1.proposalVersionId(), "APPROVED"));
        DeliveryResponse d1 = agreementService.recordDelivery(p1.proposalVersionId(),
                new DeliveryCreateRequest(internalApprovalId, "client@a.com", DeliveryChannel.EMAIL, OffsetDateTime.now(), "전달"), actorId);

        given(estimateFacade.get(internalApprovalId))
                .willReturn(new InternalApprovalView(internalApprovalId, p1.proposalVersionId(), "APPROVED"));

        FinalAgreementInput finalAgreement1 = new FinalAgreementInput(
                projectId, null, baselineId, CommercialDecision.PAID, BigDecimal.valueOf(1000000), "KRW", false, false,
                List.of(new AgreementItemInput(requestItemId, "합의범위", BigDecimal.valueOf(1000000), ChargeType.PAID)));

        agreementService.recordResponse(d1.deliveryRecordId(),
                new CustomerResponseCreateRequest(CustomerResponseStatus.APPROVED, "승인", "고객", null,
                        OffsetDateTime.now(), List.of(), finalAgreement1), actorId);

        // 2. 다른 검토 버전에서 동일한 stableKey를 다시 합의하려는 시도
        UUID newReviewVersionId = UUID.randomUUID();
        UUID newRequestItemId = UUID.randomUUID(); // requestItemId는 달라졌지만 stableKey는 동일
        given(changeRequestFacade.getReviewContext(newReviewVersionId))
                .willReturn(new ReviewContext(newReviewVersionId, projectId, baselineId, OffsetDateTime.now(), changeRequestId, 2, true));
        given(changeRequestFacade.getReviewItems(newReviewVersionId))
                .willReturn(new ReviewItemsResponse(newReviewVersionId, changeRequestId, projectId, baselineId, List.of(),
                        List.of(new ReviewItemsResponse.Item(newRequestItemId, existingStableKey, "항목2", "CHANGE", null, null, null, "CUSTOMER"))));
        given(scopeFacade.getConfirmedJudgments(newReviewVersionId))
                .willReturn(List.of(new ConfirmedJudgmentView(newRequestItemId, existingStableKey, UUID.randomUUID(),
                        ScopeStatus.OUT_OF_SCOPE, "판단2", null, OffsetDateTime.now())));

        ProposalResponse p2 = agreementService.createVersion(
                new ProposalCreateRequest(newReviewVersionId, "제안2", BigDecimal.valueOf(1000000), "KRW"), actorId);
        DeliveryResponse d2 = agreementService.recordDelivery(p2.proposalVersionId(),
                new DeliveryCreateRequest(internalApprovalId, "client@a.com", DeliveryChannel.EMAIL, OffsetDateTime.now(), "전달2"), actorId);

        given(estimateFacade.get(internalApprovalId))
                .willReturn(new InternalApprovalView(internalApprovalId, p2.proposalVersionId(), "APPROVED"));

        FinalAgreementInput duplicateInput = new FinalAgreementInput(
                projectId, null, baselineId, CommercialDecision.PAID, BigDecimal.valueOf(1000000), "KRW", false, false,
                List.of(new AgreementItemInput(newRequestItemId, "중복 합의 시도", BigDecimal.valueOf(1000000), ChargeType.PAID)));

        assertThatThrownBy(() -> agreementService.recordResponse(d2.deliveryRecordId(),
                new CustomerResponseCreateRequest(CustomerResponseStatus.APPROVED, "승인시도", "고객", null,
                        OffsetDateTime.now(), List.of(), duplicateInput), actorId))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", AgreementErrorCode.ITEM_ALREADY_FINALIZED);
    }

    @Test
    @DisplayName("금액 불일치 방어 1: 합의 항목 금액 합계와 합의 총액이 불일치하면 AMOUNT_MISMATCH로 거부된다")
    void rejectWhenItemsSumDiffersFromAgreedAmount() {
        ProposalResponse proposal = agreementService.createVersion(
                new ProposalCreateRequest(reviewVersionId, "제안", BigDecimal.valueOf(2000000), "KRW"), actorId);
        given(estimateFacade.requireApproved(any(), any(), any()))
                .willReturn(new InternalApprovalView(internalApprovalId, proposal.proposalVersionId(), "APPROVED"));
        DeliveryResponse delivery = agreementService.recordDelivery(proposal.proposalVersionId(),
                new DeliveryCreateRequest(internalApprovalId, "client@a.com", DeliveryChannel.EMAIL, OffsetDateTime.now(), "전달"), actorId);

        given(estimateFacade.get(internalApprovalId))
                .willReturn(new InternalApprovalView(internalApprovalId, proposal.proposalVersionId(), "APPROVED"));

        // 항목 합계(1,000,000) != 합의 총액(2,000,000) -> AMOUNT_MISMATCH
        FinalAgreementInput mismatchInput = new FinalAgreementInput(
                projectId, null, baselineId, CommercialDecision.PAID, BigDecimal.valueOf(2000000), "KRW", false, false,
                List.of(new AgreementItemInput(defaultItemId, "범위", BigDecimal.valueOf(1000000), ChargeType.PAID)));

        assertThatThrownBy(() -> agreementService.recordResponse(delivery.deliveryRecordId(),
                new CustomerResponseCreateRequest(CustomerResponseStatus.APPROVED, "승인", "고객", null,
                        OffsetDateTime.now(), List.of(), mismatchInput), actorId))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", AgreementErrorCode.AMOUNT_MISMATCH);
    }

    @Test
    @DisplayName("금액 불일치 방어 2: 승인된 협의안 금액과 최종 합의 총액이 다르면 APPROVAL_REQUIRED로 거부된다")
    void rejectWhenAgreedAmountDiffersFromProposal() {
        ProposalResponse proposal = agreementService.createVersion(
                new ProposalCreateRequest(reviewVersionId, "제안", BigDecimal.valueOf(2000000), "KRW"), actorId);
        given(estimateFacade.requireApproved(any(), any(), any()))
                .willReturn(new InternalApprovalView(internalApprovalId, proposal.proposalVersionId(), "APPROVED"));
        DeliveryResponse delivery = agreementService.recordDelivery(proposal.proposalVersionId(),
                new DeliveryCreateRequest(internalApprovalId, "client@a.com", DeliveryChannel.EMAIL, OffsetDateTime.now(), "전달"), actorId);

        given(estimateFacade.get(internalApprovalId))
                .willReturn(new InternalApprovalView(internalApprovalId, proposal.proposalVersionId(), "APPROVED"));

        // 항목 합계(3,000,000) == 합의 총액(3,000,000)이지만 협의안(2,000,000)과 불일치 -> APPROVAL_REQUIRED
        FinalAgreementInput unapprovedAmountInput = new FinalAgreementInput(
                projectId, null, baselineId, CommercialDecision.PAID, BigDecimal.valueOf(3000000), "KRW", false, false,
                List.of(new AgreementItemInput(defaultItemId, "범위", BigDecimal.valueOf(3000000), ChargeType.PAID)));

        assertThatThrownBy(() -> agreementService.recordResponse(delivery.deliveryRecordId(),
                new CustomerResponseCreateRequest(CustomerResponseStatus.APPROVED, "승인", "고객", null,
                        OffsetDateTime.now(), List.of(), unapprovedAmountInput), actorId))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", AgreementErrorCode.APPROVAL_REQUIRED);
    }

    @Test
    @DisplayName("AgreementFacade 타 파트 연동: F/A 파트의 합의 및 항목 조회, C 파트의 approved_change_ref 검증")
    void testAgreementFacadeInteractions() {
        ProposalResponse p = agreementService.createVersion(
                new ProposalCreateRequest(reviewVersionId, "제안", BigDecimal.valueOf(1500000), "KRW"), actorId);
        given(estimateFacade.requireApproved(any(), any(), any()))
                .willReturn(new InternalApprovalView(internalApprovalId, p.proposalVersionId(), "APPROVED"));
        DeliveryResponse d = agreementService.recordDelivery(p.proposalVersionId(),
                new DeliveryCreateRequest(internalApprovalId, "client@a.com", DeliveryChannel.EMAIL, OffsetDateTime.now(), "전달"), actorId);

        given(estimateFacade.get(internalApprovalId))
                .willReturn(new InternalApprovalView(internalApprovalId, p.proposalVersionId(), "APPROVED"));

        CustomerResponseView resp = agreementService.recordResponse(d.deliveryRecordId(),
                new CustomerResponseCreateRequest(CustomerResponseStatus.APPROVED, "승인", "고객", null, OffsetDateTime.now(), List.of(),
                        new FinalAgreementInput(projectId, null, baselineId, CommercialDecision.PAID,
                                BigDecimal.valueOf(1500000), "KRW", false, false,
                                List.of(new AgreementItemInput(defaultItemId, "범위", BigDecimal.valueOf(1500000), ChargeType.PAID)))),
                actorId);

        UUID changeAgreementId = resp.finalAgreement().changeAgreementId();
        UUID agreementItemId = resp.finalAgreement().items().get(0).agreementItemId();

        // 1. Facade 전체 합의 조회 (A 파트 등)
        AgreementView agreementView = agreementFacade.getAgreement(changeAgreementId);
        assertThat(agreementView.changeAgreementId()).isEqualTo(changeAgreementId);
        assertThat(agreementView.agreedAmount()).isEqualByComparingTo(BigDecimal.valueOf(1500000));
        assertThat(agreementView.items()).hasSize(1);

        // 2. Facade 개별 항목 조회 (F 실행·청구 파트)
        var itemView = agreementFacade.getAgreementItem(agreementItemId);
        assertThat(itemView.agreementItemId()).isEqualTo(agreementItemId);
        assertThat(itemView.agreedAmount()).isEqualByComparingTo(BigDecimal.valueOf(1500000));

        // 3. Facade approved_change_ref 검증 (C 범위 판단 파트)
        // 정상 매칭
        agreementFacade.validateApprovedChangeReference(changeAgreementId, projectId, defaultStableKey);

        // 타 프로젝트 불일치
        assertThatThrownBy(() -> agreementFacade.validateApprovedChangeReference(changeAgreementId, UUID.randomUUID(), defaultStableKey))
                .isInstanceOf(BusinessException.class);

        // 타 stableKey 불일치
        assertThatThrownBy(() -> agreementFacade.validateApprovedChangeReference(changeAgreementId, projectId, UUID.randomUUID()))
                .isInstanceOf(BusinessException.class);
    }
    @Test void registrationDetailsRoundTripAndInvalidateContentHash() {
        var details=new RegistrationDetails("변경 견적","고객 담당자",java.time.LocalDate.of(2026,12,1),"납기 별도 협의");
        var created=agreementService.createVersion(new ProposalCreateRequest(reviewVersionId,"협의 문안",new BigDecimal("150000"),"KRW",null,details),actorId);
        proposalRepository.flush();
        var stored=proposalRepository.findById(created.proposalVersionId()).orElseThrow();
        assertThat(stored.getRegistrationDetails()).isEqualTo(details);
        var changed=new RegistrationDetails("변경 견적","다른 담당자",details.validUntil(),details.deliveryImpact());
        var updated=agreementService.updateDraft(created.proposalVersionId(),new ProposalUpdateRequest("협의 문안",new BigDecimal("150000"),"KRW",changed,null,created.contentHash()),actorId);
        assertThat(updated.contentHash()).isNotEqualTo(created.contentHash());
        assertThat(updated.registrationDetails().recipient()).isEqualTo("다른 담당자");
        assertThatThrownBy(()->agreementService.updateDraft(created.proposalVersionId(),new ProposalUpdateRequest("옛 변경",new BigDecimal("150000"),"KRW",details,null,created.contentHash()),actorId)).isInstanceOf(BusinessException.class);
    }

}
