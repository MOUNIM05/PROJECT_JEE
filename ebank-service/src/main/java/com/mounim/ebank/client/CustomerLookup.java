package com.mounim.ebank.client;
public record CustomerLookup(Long customerId, String status, Customer customer, String message) { }
