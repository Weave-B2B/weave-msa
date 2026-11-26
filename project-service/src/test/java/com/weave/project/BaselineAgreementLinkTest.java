package com.weave.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import com.weave.project.entity.Baseline;
import com.weave.project.entity.Project;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BaselineAgreementLinkTest {

    @Test
    void E가_생성한_기준선에_최종합의_ID를_연결한다() {
        Baseline baseline = Baseline.createActive(mock(Project.class), 2, LocalDate.of(2026, 11, 3),
                "고객 최종 변경 합의 반영", UUID.randomUUID());
        UUID agreementId = UUID.randomUUID();

        baseline.linkChangeAgreement(agreementId);

        assertEquals(agreementId, baseline.getChangeAgreementId());
    }
}
