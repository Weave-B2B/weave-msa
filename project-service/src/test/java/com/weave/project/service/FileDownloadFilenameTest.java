package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FileDownloadFilenameTest {

    @Test
    void organizesWithCodeTitleAndVersion() {
        assertThat(FileObjectService.organizedFilename("FSP-001", "TripBranch 기능명세서", 3, "명세서 최종.pdf"))
                .isEqualTo("FSP-001_TripBranch 기능명세서_v3.pdf");
    }

    @Test
    void withoutCodeKeepsTitleAndVersion() {
        assertThat(FileObjectService.organizedFilename(null, "견적서", 1, "a.xlsx")).isEqualTo("견적서_v1.xlsx");
    }

    @Test
    void replacesCharactersNotAllowedInFilenames() {
        assertThat(FileObjectService.organizedFilename("SOW-001", "과업/지시:서*?\"<>|\\", 2, "x.pdf"))
                .isEqualTo("SOW-001_과업_지시_서________v2.pdf");
    }

    @Test
    void missingExtensionStaysWithoutExtension() {
        assertThat(FileObjectService.organizedFilename("DOC-001", "메모", 1, "noext")).isEqualTo("DOC-001_메모_v1");
    }
}
