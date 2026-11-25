package com.weave.identity;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * 루트 앱 테스트 classpath에 @SpringBootConfiguration이 둘이 되지 않도록 별도 패키지에 둔다.
 * identity-service가 옮겨진 com.weave.common·com.weave.global의 빈과 JPA 타입을 계속 찾도록
 * 애플리케이션·엔티티·리포지토리는 com.weave 전체를 스캔한다.
 */
@SpringBootApplication(scanBasePackages = "com.weave")
@EntityScan(basePackages = "com.weave")
@EnableJpaRepositories(basePackages = "com.weave")
public class IdentityServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(IdentityServiceApplication.class, args);
    }
}
