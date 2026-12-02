package com.mounim.ebank;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication
@EnableFeignClients
public class EBankApplication {
    public static void main(String[] args) { SpringApplication.run(EBankApplication.class, args); }
}
