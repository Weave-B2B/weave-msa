package com.weave.changerequest.service;

import com.weave.changerequest.dto.CreateChangeRequestRequest;
import com.weave.changerequest.dto.CreateChangeRequestResponse;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestAttachmentRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import jakarta.persistence.EntityManager;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;

class ChangeRequestServiceCrNumberTest {

    private final ChangeRequestAuditService audit = mock(ChangeRequestAuditService.class);
    private final ChangeIdentityGateway commonFacade = mock(ChangeIdentityGateway.class);
    private final ChangeRequestRepository changeRequestRepository = mock(ChangeRequestRepository.class);
    private final RequestSourceRepository requestSourceRepository = mock(RequestSourceRepository.class);
    private final RequestAttachmentRepository requestAttachmentRepository = mock(RequestAttachmentRepository.class);
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
    private final ChangeProjectGateway projectFacade = mock(ChangeProjectGateway.class);
    private final EntityManager entityManager = mock(EntityManager.class, RETURNS_DEEP_STUBS);

    private ChangeRequestService service;

    private static final UUID PROJECT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ACTOR_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @BeforeEach
    void setUp() {
        service = new ChangeRequestService(
                entityManager, audit,
                commonFacade,
                changeRequestRepository,
                requestSourceRepository,
                requestAttachmentRepository,
                validator,
                projectFacade
        );
        when(changeRequestRepository.save(any(ChangeRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        when(requestSourceRepository.save(any(RequestSource.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private CreateChangeRequestRequest sampleRequest() {
        return new CreateChangeRequestRequest(
                "결제 화면 문구 수정",
                null,
                "NORMAL",
                "결제 실패 안내 문구 수정 요청",
                "고객사 PM",
                "담당 PM",
                "EMAIL",
                OffsetDateTime.now(ZoneOffset.UTC),
                List.of()
        );
    }

    @Test
    void startsAtCr01WhenProjectHasNoSequentialNumbersEvenIfLegacyUuidExists() {
        when(changeRequestRepository.findCrNumbersByProjectId(PROJECT_ID))
                .thenReturn(List.of("CR-40324aea-e852-4411-88ec-d954143ef67c"));

        CreateChangeRequestResponse response = service.create(PROJECT_ID, ACTOR_ID, "RECEIVED", sampleRequest());

        assertThat(response.crNumber()).isEqualTo("CR-01");
        verify(projectFacade).requireProject(PROJECT_ID);
        verify(commonFacade).assertChangeRequestPermission(ACTOR_ID, PROJECT_ID, ChangeIdentityGateway.ChangeRequestAction.CREATE);
    }

    @Test
    void incrementsFromHighestNumericSuffixEvenPastNine() {
        when(changeRequestRepository.findCrNumbersByProjectId(PROJECT_ID))
                .thenReturn(List.of("CR-01", "CR-02", "CR-09", "CR-40324aea-e852-4411-88ec-d954143ef67c"));

        CreateChangeRequestResponse response = service.create(PROJECT_ID, ACTOR_ID, "RECEIVED", sampleRequest());

        assertThat(response.crNumber()).isEqualTo("CR-10");
    }

    @Test
    void formatsThreeDigitsBeyondNinetyNine() {
        when(changeRequestRepository.findCrNumbersByProjectId(PROJECT_ID))
                .thenReturn(List.of("CR-99"));

        CreateChangeRequestResponse response = service.create(PROJECT_ID, ACTOR_ID, "RECEIVED", sampleRequest());

        assertThat(response.crNumber()).isEqualTo("CR-100");
    }
}
