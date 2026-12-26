package com.mounim.credit.dto;

import java.math.BigDecimal;

public record CreditDashboardResponse(long pending, long accepted, long rejected, BigDecimal averageProcessingSeconds) { }
