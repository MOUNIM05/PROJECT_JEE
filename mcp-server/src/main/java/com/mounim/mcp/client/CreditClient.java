package com.mounim.mcp.client;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

@FeignClient(name = "credit-service", url = "${CREDIT_SERVICE_URL:}")
public interface CreditClient {
    record Deposit(BigDecimal amount, Integer durationMonths) { }
    @PostMapping("/credits") JsonNode submit(@RequestHeader("Authorization") String bearer,
                                             @RequestHeader("Idempotency-Key") String key, @RequestBody Deposit deposit);
}
