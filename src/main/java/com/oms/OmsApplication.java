package com.oms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class OmsApplication {

    public static void main(String[] args) {
        System.out.println("====== STARTING ORDER MANAGEMENT SYSTEM (ARCH: HEXAGONAL) ======");
        SpringApplication.run(OmsApplication.class, args);
    }
}
