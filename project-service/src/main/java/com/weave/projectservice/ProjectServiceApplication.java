package com.weave.projectservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = "com.weave")
@AutoConfigurationPackage(basePackages = "com.weave")
public class ProjectServiceApplication {
    public static void main(String[] args) { SpringApplication.run(ProjectServiceApplication.class, args); }
}
