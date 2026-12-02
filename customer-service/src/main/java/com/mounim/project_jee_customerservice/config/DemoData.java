package com.mounim.project_jee_customerservice.config;

import com.mounim.project_jee_customerservice.entity.Customer;
import com.mounim.project_jee_customerservice.repository.CustomerRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import java.util.List;

@Configuration
@ConditionalOnProperty(name = "app.demo.seed", havingValue = "true")
public class DemoData {
    @Bean
    CommandLineRunner seedCustomers(CustomerRepository repository) {
        return args -> {
            if (repository.count() == 0) repository.saveAll(List.of(
                    new Customer("Alice Demo", "alice@example.test"),
                    new Customer("Bob Demo", "bob@example.test")));
        };
    }
}
