package com.mounim.ebank.service;

import com.mounim.ebank.client.*;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.stereotype.Service;

@Service
public class CustomerGateway {
    private final CustomerClient client;
    public CustomerGateway(CustomerClient client) { this.client = client; }

    @CircuitBreaker(name = "customerService", fallbackMethod = "unavailable")
    public CustomerLookup resolve(Long id) {
        return new CustomerLookup(id, "AVAILABLE", client.findById(id), "Client obtenu via OpenFeign.");
    }

    public CustomerLookup unavailable(Long id, Throwable failure) {
        if (failure instanceof CustomerMissingException)
            return new CustomerLookup(id, "NOT_FOUND", null, "Le client distant n'existe plus.");
        // Aucun faux nom, email ou solde n'est retourne par le fallback.
        return new CustomerLookup(id, "UNAVAILABLE", null, "Customer-Service indisponible ; reessayer plus tard.");
    }
}
