package com.zood.cex;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class YoutiaoCexApplication {
    public static void main(String[] args) {
        SpringApplication.run(YoutiaoCexApplication.class, args);
    }
}
