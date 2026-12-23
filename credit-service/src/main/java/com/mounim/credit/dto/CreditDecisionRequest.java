package com.mounim.credit.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreditDecisionRequest(@NotBlank @Size(max = 1000) String reason) { }
