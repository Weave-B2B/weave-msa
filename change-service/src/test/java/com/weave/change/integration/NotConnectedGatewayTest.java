package com.weave.change.integration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.weave.global.exception.BusinessException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NotConnectedGatewayTest {
    @Test
    @DisplayName("변경 프로젝트 연결 전 대표 메서드는 503 오류를 던진다")
    void changeProjectGatewayThrows503() {
        assertUnavailable(() -> new NotConnectedChangeProjectGateway().requireProject(UUID.randomUUID()));
    }

    @Test
    @DisplayName("변경 인증 연결 전 대표 메서드는 503 오류를 던진다")
    void changeIdentityGatewayThrows503() {
        assertUnavailable(() -> new NotConnectedChangeIdentityGateway().assertProjectAccess(UUID.randomUUID(), UUID.randomUUID()));
    }

    @Test
    @DisplayName("범위 프로젝트 연결 전 대표 메서드는 503 오류를 던진다")
    void scopeProjectGatewayThrows503() {
        assertUnavailable(() -> new com.weave.scope.integration.NotConnectedScopeProjectGateway().getChunks(List.of()));
    }

    @Test
    @DisplayName("범위 인증 연결 전 대표 메서드는 503 오류를 던진다")
    void scopeIdentityGatewayThrows503() {
        assertUnavailable(() -> new com.weave.scope.integration.NotConnectedScopeIdentityGateway().assertProjectAccess(UUID.randomUUID(), UUID.randomUUID()));
    }

    @Test
    @DisplayName("견적 프로젝트 연결 전 대표 메서드는 503 오류를 던진다")
    void estimateProjectGatewayThrows503() {
        assertUnavailable(() -> new com.weave.estimate.integration.NotConnectedEstimateProjectGateway().findCurrentRateCard(UUID.randomUUID()));
    }

    @Test
    @DisplayName("견적 인증 연결 전 대표 메서드는 503 오류를 던진다")
    void estimateAuthorizationGatewayThrows503() {
        assertUnavailable(() -> new com.weave.estimate.integration.NotConnectedEstimateAuthorizationGateway().assertProjectAccess(UUID.randomUUID(), UUID.randomUUID()));
    }

    @Test
    @DisplayName("실행 프로젝트 연결 전 대표 메서드는 503 오류를 던진다")
    void runProjectGatewayThrows503() {
        assertUnavailable(() -> new com.weave.run.integration.NotConnectedRunProjectGateway().findCurrentRateCard(UUID.randomUUID()));
    }

    @Test
    @DisplayName("실행 인증 연결 전 대표 메서드는 503 오류를 던진다")
    void runAuthorizationGatewayThrows503() {
        assertUnavailable(() -> new com.weave.run.integration.NotConnectedRunAuthorizationGateway().assertProjectAccess(UUID.randomUUID(), UUID.randomUUID()));
    }

    private void assertUnavailable(org.assertj.core.api.ThrowableAssert.ThrowingCallable executable) {
        assertThatThrownBy(executable)
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode().getStatus())
                .isEqualTo(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
    }
}
