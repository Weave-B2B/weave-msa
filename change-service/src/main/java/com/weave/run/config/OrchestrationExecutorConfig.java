package com.weave.run.config;

import java.util.concurrent.Executor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class OrchestrationExecutorConfig {

    /** 요청 등록 응답을 막지 않도록 AI 초안 자동 시작을 따로 돌린다 */
    @Bean(name = "orchestrationTaskExecutor")
    public Executor orchestrationTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("orch-start-");
        executor.initialize();
        return executor;
    }
}
