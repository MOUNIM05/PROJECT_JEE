package com.mounim.mcp.client;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

@FeignClient(name = "ebank-service", url = "${EBANK_SERVICE_URL:}")
public interface BankReadClient {
    @GetMapping("/accounts") JsonNode accounts(@RequestParam("customerId") Long customerId);
    @GetMapping("/accounts/{id}/balance") JsonNode balance(@PathVariable("id") String id);
    @GetMapping("/accounts/{id}/operations") JsonNode operations(@PathVariable("id") String id,
                                                                @RequestParam("page") int page, @RequestParam("size") int size);
}
