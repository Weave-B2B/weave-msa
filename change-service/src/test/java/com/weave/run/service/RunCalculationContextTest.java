package com.weave.run.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.global.util.BusinessTime;
import com.weave.run.config.InternalRunProperties;
import com.weave.run.dto.RunDtos.UpdateCalculationContextRequest;
import com.weave.run.entity.AnalysisRun;
import com.weave.run.entity.RunInput;
import com.weave.run.entity.RunOperation;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.run.integration.RunProjectGateway;
import com.weave.run.repository.*;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class RunCalculationContextTest {
    private final AnalysisRunRepository runs = mock(AnalysisRunRepository.class);
    private final RunInputRepository inputs = mock(RunInputRepository.class);
    private final RunOperationRepository operations = mock(RunOperationRepository.class);
    private final RunProjectGateway projects = mock(RunProjectGateway.class);
    private final UUID actor = UUID.randomUUID();
    private final UUID project = UUID.randomUUID();
    private final UUID card = UUID.randomUUID();
    private final AnalysisRun run = AnalysisRun.create(project, UUID.randomUUID(), actor, OffsetDateTime.now());
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    private RunStateService service() {
        var beans = new DefaultListableBeanFactory();
        beans.registerSingleton("projects", projects);
        beans.registerSingleton("coordinations", mock(RunCoordinationRepository.class));
        when(runs.findForUpdate(run.getRunId())).thenReturn(Optional.of(run));
        return new RunStateService(runs, mock(RunResultRepository.class), operations,
                mock(RunReviewResolutionRepository.class), inputs, mock(RunAuthorizationGateway.class),
                mock(ChangeRequestFacade.class), new InternalRunProperties("test", 4096), mapper,
                Clock.systemUTC(), beans.getBeanProvider(RunCoordinationRepository.class),
                beans.getBeanProvider(RunProjectGateway.class));
    }

    private UpdateCalculationContextRequest request(UUID workbook, String hash) {
        return new UpdateCalculationContextRequest(run.getStateRevision(), "recalculate-1",
                card.toString(), workbook, hash, "단가 갱신", actor);
    }

    @Test
    void contextIsAppendedAndDuplicateOperationDoesNotAppendAgain() throws Exception {
        var service = service();
        when(projects.findRateCardById(project, card)).thenReturn(Optional.of(
                new RunProjectGateway.RateCardView(card, BusinessTime.today())));
        var request = request(null, null);
        var receipt = service.updateCalculationContext(actor, run.getRunId(), request);

        var input = ArgumentCaptor.forClass(RunInput.class);
        verify(inputs).save(input.capture());
        assertThat(input.getValue().getKind()).isEqualTo(RunInput.CALCULATION_CONTEXT);
        assertThat(input.getValue().getInputRevision()).isEqualTo(1);
        assertThat(mapper.readTree(input.getValue().getPayload()).path("rate_card_id").asText())
                .isEqualTo(card.toString());
        verify(projects).assertImpactWorkbookCurrent(project, null, null);

        var operation = ArgumentCaptor.forClass(RunOperation.class);
        verify(operations).save(operation.capture());
        when(operations.findByRunIdAndOperationId(run.getRunId(), request.operationId()))
                .thenReturn(Optional.of(operation.getValue()));
        var replay = service.updateCalculationContext(actor, run.getRunId(), request);
        assertThat(replay.stateRevision()).isEqualTo(receipt.stateRevision());
        verify(inputs, times(1)).save(any());
        verify(operations, times(1)).save(any());
    }

    @Test
    void futureRateCardCannotBeSaved() {
        var service = service();
        when(projects.findRateCardById(project, card)).thenReturn(Optional.of(
                new RunProjectGateway.RateCardView(card, BusinessTime.today().plusDays(1))));

        assertThatThrownBy(() -> service.updateCalculationContext(actor, run.getRunId(), request(null, null)))
                .hasMessageContaining("미래인 예약 단가표");
        verify(inputs, never()).save(any());
        verify(operations, never()).save(any());
    }

    @Test
    void workbookVersionAndHashMustBeProvidedTogether() {
        var service = service();
        when(projects.findRateCardById(project, card)).thenReturn(Optional.of(
                new RunProjectGateway.RateCardView(card, BusinessTime.today())));

        assertThatThrownBy(() -> service.updateCalculationContext(actor, run.getRunId(),
                request(UUID.randomUUID(), null))).hasMessageContaining("함께 지정");
        verify(inputs, never()).save(any());
    }
}
