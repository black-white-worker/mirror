package com.biaojing;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.biaojing.mapper")
public class BiaojingApplication {

    public static void main(String[] args) {
        SpringApplication.run(BiaojingApplication.class, args);
    }
}
