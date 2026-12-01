package com.example.healthdemo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class HealthDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(HealthDemoApplication.class, args);
    }
}
