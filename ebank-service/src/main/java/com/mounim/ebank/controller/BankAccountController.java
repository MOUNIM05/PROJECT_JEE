package com.mounim.ebank.controller;

import com.mounim.ebank.dto.*;
import com.mounim.ebank.entity.OperationType;
import com.mounim.ebank.service.BankAccountService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/accounts")
public class BankAccountController {
    private final BankAccountService service;
    public BankAccountController(BankAccountService service) { this.service = service; }
    @GetMapping
    public List<AccountResponse> list(@RequestParam(required = false) Long customerId, @RequestParam(defaultValue="false") boolean includeClosed) { return service.findAll(customerId, includeClosed); }
    @GetMapping("/audit") public List<OperationResponse> audit() { return service.audit(); }
    @PostMapping("/transfers")
    public TransferResponse transfer(@Valid @RequestBody TransferRequest request, @RequestHeader(name="Idempotency-Key", required=false) String key) { return service.transfer(request, key); }
    @GetMapping("/{id}")
    public AccountResponse get(@PathVariable String id) { return service.findById(id); }
    @GetMapping("/{id}/balance")
    public BalanceResponse balance(@PathVariable String id) { return service.balance(id); }
    @GetMapping("/{id}/operations")
    public List<OperationResponse> history(@PathVariable String id, @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) { return service.history(id, page, size); }
    @PostMapping
    public ResponseEntity<AccountResponse> create(@Valid @RequestBody CreateAccountRequest request) {
        var account = service.create(request);
        return ResponseEntity.created(URI.create("/accounts/" + account.id())).body(account);
    }
    @PutMapping("/{id}")
    public AccountResponse update(@PathVariable String id, @Valid @RequestBody UpdateAccountRequest request) { return service.update(id, request); }
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) { service.delete(id); return ResponseEntity.noContent().build(); }
    @PostMapping("/{id}/credit")
    public OperationResponse credit(@PathVariable String id, @Valid @RequestBody AmountRequest request, @RequestHeader(name="Idempotency-Key", required=false) String key) {
        return service.operate(id, request.amount(), OperationType.CREDIT, key, request.description());
    }
    @PostMapping("/{id}/debit")
    public OperationResponse debit(@PathVariable String id, @Valid @RequestBody AmountRequest request, @RequestHeader(name="Idempotency-Key", required=false) String key) {
        return service.operate(id, request.amount(), OperationType.DEBIT, key, request.description());
    }
}
