package com.doctrace.rag;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync
@MapperScan("com.doctrace.rag.**.mapper")
public class DocTraceBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(DocTraceBackendApplication.class, args);
    }
}
