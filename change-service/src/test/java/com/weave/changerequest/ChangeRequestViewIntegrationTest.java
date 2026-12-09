package com.weave.changerequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.service.ChangeRequestTrashService;
import com.weave.changerequest.service.ChangeRequestViewService;
import com.weave.changeservice.ChangeServiceApplication;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/** 신규 변경 요청 알림: 구성원이 된 뒤 등록·아직 열지 않은·끝나지 않은 요청만 신규, 열면 빠진다 */
@SpringBootTest(classes = ChangeServiceApplication.class, properties = "spring.datasource.hikari.maximum-pool-size=2")
@DirtiesContext
@Transactional
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class ChangeRequestViewIntegrationTest {
    @Autowired private ChangeRequestRepository changeRequestRepository;
    @Autowired private ChangeRequestViewService viewService;
    @Autowired private ChangeRequestTrashService trashService;
    @MockitoBean private ChangeIdentityGateway identity;
    @MockitoBean private com.weave.change.integration.ChangeProjectGateway project;

    @Test
    void countsOnlyUnviewedOpenRequestsCreatedAfterJoining() {
        UUID projectId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        when(identity.getProjectIdsOf(memberId)).thenReturn(Set.of(projectId));

        var since = java.time.OffsetDateTime.now().minusDays(3);
        when(identity.getMemberJoinedAt(memberId)).thenReturn(since);
        var old = save(projectId, "CR-1", "RECEIVED", since.minusDays(1), memberId);
        var fresh = save(projectId, "CR-2", "RECEIVED", since.plusSeconds(5), memberId);
        var closed = save(projectId, "CR-3", "CLOSED", since.plusSeconds(5), memberId);

        assertThat(viewService.countNew(memberId)).isEqualTo(1);
        assertThat(viewService.newIds(memberId, List.of(old, fresh, closed))).containsExactly(fresh.getChangeRequestId());

        viewService.markViewed(projectId, fresh.getChangeRequestId(), memberId);
        viewService.markViewed(projectId, fresh.getChangeRequestId(), memberId);

        assertThat(viewService.countNew(memberId)).isZero();
        assertThat(viewService.newIds(memberId, List.of(old, fresh, closed))).isEmpty();

        // 누가 연 요청도 완전 삭제할 수 있다 (읽음 기록을 함께 지운다)
        when(project.findMembershipContext(projectId)).thenReturn(java.util.Optional.of(
                new com.weave.change.integration.ChangeProjectGateway.ProjectMembershipContext(projectId, UUID.randomUUID())));
        trashService.delete(projectId, fresh.getChangeRequestId(), memberId);
        trashService.purge(projectId, fresh.getChangeRequestId(), memberId);
        assertThat(changeRequestRepository.findById(fresh.getChangeRequestId())).isEmpty();
    }

    private ChangeRequest save(UUID projectId, String number, String status, java.time.OffsetDateTime createdAt, UUID memberId) {
        return changeRequestRepository.save(ChangeRequest.create(projectId, null, number, number, "NORMAL", status, createdAt, memberId));
    }
}
