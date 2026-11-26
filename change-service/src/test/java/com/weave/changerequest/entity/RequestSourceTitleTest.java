package com.weave.changerequest.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RequestSourceTitleTest {

    private RequestSource source() {
        return RequestSource.create(null, "원문", "고객", "담당", "GMAIL_AUTO", OffsetDateTime.now(), "h", OffsetDateTime.now(), UUID.randomUUID());
    }

    @Test
    @DisplayName("Agent 1 제목은 공백을 정리해 저장하고 20자를 넘으면 자른다")
    void truncatesTitle() {
        RequestSource source = source();

        source.updateTitle("  상품 검색  필터 유지 확인 및 영문 상세페이지 추가 ");

        assertThat(source.getTitle()).isEqualTo("상품 검색 필터 유지 확인 및 영문");
        assertThat(source.getTitle().length()).isLessThanOrEqualTo(RequestSource.TITLE_MAX_LENGTH);
    }

    @Test
    @DisplayName("빈 제목은 기존 제목을 지우지 않는다")
    void keepsTitleWhenBlank() {
        RequestSource source = source();
        source.updateTitle("상품 리뷰 기능 추가");

        source.updateTitle(" ");
        source.updateTitle(null);

        assertThat(source.getTitle()).isEqualTo("상품 리뷰 기능 추가");
    }
}
