package com.mounim.ebank.dto;
public record TransferResponse(String reference, OperationResponse debit, OperationResponse credit) { }
