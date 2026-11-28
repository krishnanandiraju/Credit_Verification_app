package com.cvp.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class CvpApplication {
    public static void main(String[] args) {
        SpringApplication.run(CvpApplication.class, args);
    }
}
