package com.mounim.mcp.client;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

@FeignClient(name = "customer-service", url = "${CUSTOMER_SERVICE_URL:}")
public interface CustomerReadClient {
    @GetMapping("/customers") JsonNode findAll();
    @GetMapping("/customers/{id}") JsonNode findById(@PathVariable("id") Long id);
}
