package com.weave.global.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;

/**
 * storage.s3.* 설정.
 *
 * @param endpoint         서버가 S3에 접속하는 주소. LocalStack 등 (운영 AWS는 비움)
 * @param publicEndpoint   Presigned URL에 넣을 주소 (Postman·브라우저가 접속). 비우면 endpoint 사용.
 *                         백엔드를 Docker로 띄우면 endpoint=http://localstack:4566, publicEndpoint=http://localhost:4566
 * @param pathStyleAccess  LocalStack은 true (http://host/버킷/키 형태)
 * @param accessKey        비우면 AWS 기본 자격 증명 체인 사용
 * @param autoCreateBucket 시작 시 버킷이 없으면 생성 (local 전용으로 켬)
 */
@ConfigurationProperties(prefix = "storage.s3")
public record S3Properties(
        String bucket,
        @DefaultValue("ap-northeast-2") String region,
        URI endpoint,
        URI publicEndpoint,
        boolean pathStyleAccess,
        String accessKey,
        String secretKey,
        @DefaultValue("15m") Duration presignExpiration,
        boolean autoCreateBucket
) {
}
