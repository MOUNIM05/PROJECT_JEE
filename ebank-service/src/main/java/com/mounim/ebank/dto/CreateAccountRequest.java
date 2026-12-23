package com.mounim.ebank.dto;
import com.mounim.ebank.entity.AccountType;
import jakarta.validation.constraints.*;
public record CreateAccountRequest(@NotNull AccountType type, @NotNull @Positive Long customerId) { }
