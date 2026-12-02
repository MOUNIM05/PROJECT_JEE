package com.mounim.ebank.service;

import com.mounim.ebank.dto.*;
import com.mounim.ebank.entity.*;
import com.mounim.ebank.exception.BankingException;
import com.mounim.ebank.repository.*;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class BankAccountService {
    private static final BigDecimal MAX_BALANCE = new BigDecimal("99999999999999999.99");
    private final BankAccountRepository accounts;
    private final BankOperationRepository operations;
    private final CustomerGateway customers;

    public BankAccountService(BankAccountRepository accounts, BankOperationRepository operations, CustomerGateway customers) {
        this.accounts = accounts;
        this.operations = operations;
        this.customers = customers;
    }
    public List<AccountResponse> findAll(Long customerId) {
        var result = customerId == null ? accounts.findAll(Sort.by("createdAt"))
                : accounts.findByCustomerIdOrderByCreatedAtAsc(customerId);
        return result.stream().map(AccountResponse::from).toList();
    }
    public AccountResponse findById(String id) { return AccountResponse.from(findAccount(id)); }
    public BalanceResponse balance(String id) {
        return new BalanceResponse(id, findAccount(id).getBalance(), "MAD", true);
    }
    public List<OperationResponse> history(String id, int page, int size) {
        findAccount(id);
        if (page < 0 || size < 1 || size > 100) throw new IllegalArgumentException("Pagination invalide");
        return operations.findByBankAccountIdOrderByOperationDateDescIdDesc(id, PageRequest.of(page, size))
                .stream().map(OperationResponse::from).toList();
    }
    @Transactional
    public AccountResponse create(CreateAccountRequest request) {
        var owner = customers.resolve(request.customerId());
        if ("NOT_FOUND".equals(owner.status())) throw new BankingException(HttpStatus.NOT_FOUND, "Client introuvable.");
        if (!"AVAILABLE".equals(owner.status())) throw new BankingException(HttpStatus.SERVICE_UNAVAILABLE, owner.message());
        return AccountResponse.from(accounts.save(new BankAccount(UUID.randomUUID().toString(), request.type(), request.customerId())));
    }
    @Transactional
    public AccountResponse update(String id, UpdateAccountRequest request) {
        BankAccount account = lockAccount(id);
        account.setType(request.type());
        return AccountResponse.from(account);
    }
    @Transactional
    public void delete(String id) {
        BankAccount account = lockAccount(id);
        if (account.getBalance().signum() != 0)
            throw new BankingException(HttpStatus.CONFLICT, "Le solde doit etre nul avant la suppression du compte fictif.");
        operations.deleteByBankAccountId(id);
        accounts.delete(account);
    }
    @Transactional
    public OperationResponse operate(String id, BigDecimal amount, OperationType type) {
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2 || amount.compareTo(MAX_BALANCE) > 0)
            throw new IllegalArgumentException("Montant invalide");
        // Le verrou SQL serialise les ecritures concurrentes sur un meme compte.
        BankAccount account = lockAccount(id);
        BigDecimal newBalance = type == OperationType.CREDIT ? account.getBalance().add(amount) : account.getBalance().subtract(amount);
        if (newBalance.signum() < 0) throw new BankingException(HttpStatus.CONFLICT, "Solde insuffisant.");
        if (newBalance.compareTo(MAX_BALANCE) > 0) throw new BankingException(HttpStatus.CONFLICT, "Plafond de simulation depasse.");
        account.setBalance(newBalance);
        // Solde et historique sont enregistres dans une seule transaction.
        return OperationResponse.from(operations.save(new BankOperation(account, amount, type)));
    }
    private BankAccount findAccount(String id) {
        return accounts.findById(id).orElseThrow(() -> missing(id));
    }
    private BankAccount lockAccount(String id) {
        return accounts.findByIdForUpdate(id).orElseThrow(() -> missing(id));
    }
    private BankingException missing(String id) { return new BankingException(HttpStatus.NOT_FOUND, "Compte introuvable : " + id); }
}
