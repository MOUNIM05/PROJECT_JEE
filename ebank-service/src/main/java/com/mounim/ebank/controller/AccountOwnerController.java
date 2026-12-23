package com.mounim.ebank.controller;
import com.mounim.ebank.client.CustomerLookup;
import com.mounim.ebank.service.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/accounts")
public class AccountOwnerController {
    private final BankAccountService accounts;
    private final CustomerGateway customers;
    public AccountOwnerController(BankAccountService accounts, CustomerGateway customers) {
        this.accounts = accounts; this.customers = customers;
    }
    @GetMapping("/{id}/owner")
    public CustomerLookup owner(@PathVariable String id) { return customers.resolve(accounts.findById(id).customerId()); }
}
