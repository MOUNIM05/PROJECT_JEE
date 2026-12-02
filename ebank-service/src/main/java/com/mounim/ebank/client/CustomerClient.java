package com.mounim.ebank.client;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

@FeignClient(name = "customer-service", url = "${app.customer.url:}", configuration = CustomerFeignConfiguration.class)
public interface CustomerClient {
    @GetMapping("/customers/{id}")
    Customer findById(@PathVariable("id") Long id);
}
