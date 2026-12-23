package com.mounim.ebank.dto;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
public record AmountRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount, @Size(max=200) String description) { }
