package com.weave.global.storage;

import java.util.OptionalLong;

/**
 * 파일 저장소 (S3). 파일 내용은 서버를 거치지 않고 클라이언트가 Presigned URL로 직접 올리고 받는다.
 */
public interface ObjectStorage {

    /** 업로드용 PUT URL. 클라이언트는 같은 Content-Type 헤더로 PUT 해야 한다. */
    PresignedUrl presignUpload(String objectKey, String contentType);

    /** 다운로드용 GET URL. inline=true면 브라우저에서 열고, false면 다운로드 */
    PresignedUrl presignDownload(String objectKey, String filename, String contentType, boolean inline);

    /** 저장된 객체 크기. 객체가 없으면 empty */
    OptionalLong findObjectSize(String objectKey);

    /** 서버가 직접 읽는 작은 객체 (AI 색인 manifest 등). 설정한 버킷만 읽는다. 객체가 없으면 empty */
    java.util.Optional<byte[]> readObject(String bucket, String objectKey);

    /** 서버가 직접 올리는 파일 (메일 첨부 자동 저장 등) */
    void putObject(String objectKey, byte[] content, String contentType);

    /** 객체 삭제 (문서 완전 삭제). 없는 객체여도 오류 없이 끝난다 */
    void deleteObject(String objectKey);
}
