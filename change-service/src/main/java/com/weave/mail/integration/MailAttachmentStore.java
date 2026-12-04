package com.weave.mail.integration;

import java.util.UUID;

/** 메일 첨부파일을 프로젝트 문서함에 저장한다 (project-service) */
public interface MailAttachmentStore {

    /** 저장한(또는 같은 내용으로 이미 있던) 파일 ID */
    UUID store(UUID projectId, UUID createdBy, String filename, String mimeType, byte[] content);
}
