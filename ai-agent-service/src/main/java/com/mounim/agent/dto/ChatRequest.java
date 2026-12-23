package com.mounim.agent.dto;
import jakarta.validation.constraints.*;

public record ChatRequest(@NotBlank @Size(max = 2000) String message,
                          @Pattern(regexp = "(?i)fr|en") String language,
                          @Positive Long customerId,
                          @Size(max = 36) @Pattern(regexp = "[A-Za-z0-9-]+") String accountId) { }
