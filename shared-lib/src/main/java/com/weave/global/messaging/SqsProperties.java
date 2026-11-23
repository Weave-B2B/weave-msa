package com.weave.global.messaging;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 백엔드 ↔ AI 서버 비동기 연동(SQS) 설정 (app.sqs).
 *
 * enabled=false(기본)면 지금처럼 AI 서버를 HTTP로 부르고 결과도 내부 API(/internal/**)로 받는다.
 * enabled=true면 요청을 요청 큐에 발행하고, 결과는 결과 큐에서 받는다. AI 쪽도 RESULT_TRANSPORT=sqs + 워커가 있어야 한다.
 *
 * @param endpoint          로컬 LocalStack 주소 (http://localhost:4566). 배포는 비운다
 * @param accessKey         로컬 LocalStack용 키. 비우면 기본 자격 증명(Pod IAM 역할)
 * @param visibilitySeconds 결과를 받아 반영하는 동안 다른 인스턴스가 못 가져가게 하는 시간
 * @param maxReceiveCount   결과 큐 DLQ 최대 수신 횟수와 같게 둔다. 마지막 수신에서도 반영하지 못하면 실패로 남기고 지운다
 */
@ConfigurationProperties(prefix = "app.sqs")
public record SqsProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("ap-northeast-2") String region,
        URI endpoint,
        String accessKey,
        String secretKey,
        String indexRequestUrl,
        String indexResultUrl,
        String analysisRequestUrl,
        String analysisResultUrl,
        @DefaultValue("60") int visibilitySeconds,
        @DefaultValue("3") int maxReceiveCount
) {
}
