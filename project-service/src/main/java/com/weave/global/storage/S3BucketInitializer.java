package com.weave.global.storage;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * storage.s3.auto-create-bucket=true(local)일 때 시작 시 버킷이 없으면 만든다.
 * LocalStack이 꺼져 있어도 서버는 뜨도록 경고 로그만 남긴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "storage.s3", name = "auto-create-bucket", havingValue = "true")
public class S3BucketInitializer implements ApplicationRunner {

    private final S3Client s3Client;
    private final S3Properties properties;

    @Override
    public void run(ApplicationArguments args) {
        String bucket = properties.bucket();
        try {
            s3Client.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
            log.info("S3 버킷 확인: {}", bucket);
        } catch (S3Exception e) {
            if (e instanceof NoSuchBucketException || e.statusCode() == 404) {
                createBucket(bucket);
            } else {
                log.warn("S3 버킷 확인 실패 ({}): {}", bucket, e.getMessage());
            }
        } catch (SdkException e) {
            log.warn("S3 버킷 확인 실패 ({}): LocalStack이 실행 중인지 확인하세요. {}", bucket, e.getMessage());
        }
    }

    private void createBucket(String bucket) {
        try {
            CreateBucketRequest.Builder request = CreateBucketRequest.builder().bucket(bucket);
            if (!"us-east-1".equals(properties.region())) {
                request.createBucketConfiguration(c -> c.locationConstraint(properties.region()));
            }
            s3Client.createBucket(request.build());
            log.info("S3 버킷 생성: {}", bucket);
        } catch (SdkException e) {
            log.warn("S3 버킷 생성 실패 ({}): {}", bucket, e.getMessage());
        }
    }
}
