package com.mounim.credit.dto;

import com.mounim.credit.enums.CreditChannel;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

public record CreateCreditRequest(
        @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount,
        @NotNull @Positive Integer durationMonths,
        CreditChannel channel) { }
