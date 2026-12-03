package com.weave.changerequest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.agreement.repository.ChangeAgreementRepository;
import com.weave.changerequest.repository.ReviewVersionRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BaselineEvidenceUsageTest {
    private final ChangeAgreementRepository agreements = mock(ChangeAgreementRepository.class);
    private final ReviewVersionRepository reviews = mock(ReviewVersionRepository.class);
    private final BaselineEvidenceUsage usage = new BaselineEvidenceUsage(agreements, reviews);

    @Test
    void 합의나_판단_검토에_쓰인_기준선을_합쳐_돌려준다() {
        UUID agreed = UUID.randomUUID(), reviewed = UUID.randomUUID(), unused = UUID.randomUUID();
        List<UUID> ids = List.of(agreed, reviewed, unused);
        when(agreements.findUsedBaselineIds(ids)).thenReturn(List.of(agreed));
        when(reviews.findUsedBaselineIds(ids)).thenReturn(List.of(reviewed, agreed));

        assertThat(usage.usedBaselineIds(ids)).containsExactlyInAnyOrder(agreed, reviewed);
    }

    @Test
    void 빈_목록이면_조회하지_않는다() {
        assertThat(usage.usedBaselineIds(List.of())).isEmpty();
        verify(agreements, never()).findUsedBaselineIds(any());
        verify(reviews, never()).findUsedBaselineIds(any());
    }
}
