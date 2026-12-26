package com.classnote.aiclassnoteasr;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.classnote.aiclassnoteasr.mapper")
public class AiClassnoteAsrApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiClassnoteAsrApplication.class, args);
    }
}