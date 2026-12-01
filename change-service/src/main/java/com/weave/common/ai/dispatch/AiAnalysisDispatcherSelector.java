package com.weave.common.ai.dispatch;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 현재 설정(HTTP/SQS)에서 실제로 AI 서버로 보낼 수 있는 디스패처를 고른다.
 * 컨트롤러가 "재시도 가능한지"를 먼저 판단하는 데 쓴다(지원하지 않는 유형을 QUEUED로 만들어 멈추지 않게).
 */
@Component
@RequiredArgsConstructor
public class AiAnalysisDispatcherSelector {

    private final List<AiAnalysisDispatcher> dispatchers;

    public boolean supports(String analysisType) {
        return dispatchers.stream().anyMatch(dispatcher -> dispatcher.supports(analysisType));
    }
}
