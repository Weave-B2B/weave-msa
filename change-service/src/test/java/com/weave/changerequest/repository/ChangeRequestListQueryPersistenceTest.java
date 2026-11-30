package com.weave.changerequest.repository;

import com.weave.changeservice.ChangeServiceApplication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** #124 목록 쿼리(첫 원문 출처, 워크스페이스 검색)가 실제 DB에서 실행되는지 확인한다. WEAVE_DB_TEST=true 일 때만 실행 */
@SpringBootTest
@ContextConfiguration(classes = ChangeServiceApplication.class)
@Transactional
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class ChangeRequestListQueryPersistenceTest {

    @Autowired
    private RequestSourceRepository requestSourceRepository;

    @Autowired
    private ChangeRequestRepository changeRequestRepository;

    @Test
    @DisplayName("원문 출처 목록 쿼리와 요청자 검색이 포함된 워크스페이스 목록 쿼리가 실행된다")
    void runsListQueries() {
        assertThat(requestSourceRepository.findListSources(List.of(UUID.randomUUID()))).isEmpty();
        var page = changeRequestRepository.findAll(
                ChangeRequestSpecifications.forProjects(List.of(UUID.randomUUID()), "고객_100%", "RECEIVED"),
                PageRequest.of(0, 20));
        assertThat(page.getContent()).isEmpty();
    }
}
