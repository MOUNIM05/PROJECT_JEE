package com.mounim.ebank.dto;
import com.mounim.ebank.entity.AccountType;
import jakarta.validation.constraints.NotNull;
public record UpdateAccountRequest(@NotNull AccountType type) { }
