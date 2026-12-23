package com.mounim.credit;

import com.mounim.security.ServiceSecurityAutoConfiguration;
import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Bean;

@SpringBootApplication(exclude = ServiceSecurityAutoConfiguration.class)
@EnableFeignClients
public class CreditServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(CreditServiceApplication.class, args);
    }

    @Bean
    Clock creditClock() {
        return Clock.systemUTC();
    }
}
