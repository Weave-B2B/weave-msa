package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.weave.global.exception.BusinessException;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.entity.Project;
import com.weave.project.repository.JobRoleRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class EffectiveRateCardSnapshotServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final JobRoleRepository roles = mock(JobRoleRepository.class);
    private final EffectiveRateCardSnapshotService service = new EffectiveRateCardSnapshotService(jdbc, roles);
    private final Project project = mock(Project.class);

    @Test void legacyCardIsPreservedWhenNoCompanyStandardExists() {
        when(jdbc.queryForList(anyString(), any(UUID.class), any(LocalDate.class))).thenReturn(List.of());
        var card = card("8", "KRW");
        assertThat(service.current(project, card)).contains(card);
        verifyNoInteractions(roles);
    }

    @Test void incompatibleUnitsAreRejectedBeforeCreatingSnapshot() {
        when(project.getCompanyId()).thenReturn(UUID.randomUUID());
        when(project.getProjectCurrency()).thenReturn("KRW");
        when(jdbc.queryForList(anyString(), any(UUID.class), any(LocalDate.class))).thenReturn(List.of(Map.of(
                "id", UUID.randomUUID(), "hours_per_md", new BigDecimal("8"), "currency", "KRW")));
        assertThatThrownBy(() -> service.current(project, card("7", "KRW")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("1MD");
        verifyNoInteractions(roles);
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    private static RateCardResponse card(String hours, String currency) {
        return new RateCardResponse(UUID.randomUUID(), 1, LocalDate.now(), new BigDecimal(hours), currency, List.of(), null, UUID.randomUUID());
    }
}
