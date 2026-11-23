package com.weave;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 청구 서비스. com.weave 아래를 읽으므로 shared-lib의 공통 설정(com.weave.global)도 함께 등록된다. */
@SpringBootApplication
public class BillingServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(BillingServiceApplication.class, args);
    }
}
