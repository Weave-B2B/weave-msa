package com.weave.project.entity;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentTitleFollowTest {

    private Document doc(String title) {
        return Document.create(null, title, com.weave.project.entity.enums.DocumentType.FUNCTIONAL_SPEC, "FSP-001", UUID.randomUUID());
    }

    @Test
    void 파일_이름에서_온_이름은_새_버전_파일_이름을_따라간다() {
        Document d = doc("FSP-VD-001-v1.0");
        d.followVersionFilename("FSP-VD-001-v3.0.pdf");
        assertThat(d.getDocumentTitle()).isEqualTo("FSP-VD-001-v3.0");
    }

    @Test
    void 사람이_정한_이름이나_다른_문서_파일이면_그대로_둔다() {
        Document named = doc("여행 서비스 기능명세서");
        named.followVersionFilename("FSP-VD-001-v2.0.pdf");
        assertThat(named.getDocumentTitle()).isEqualTo("여행 서비스 기능명세서");

        Document other = doc("FSP-VD-001-v1.0");
        other.followVersionFilename("CTR-VD-001-v2.0.pdf");
        assertThat(other.getDocumentTitle()).isEqualTo("FSP-VD-001-v1.0");
    }
}
