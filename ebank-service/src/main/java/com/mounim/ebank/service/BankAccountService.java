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
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;

@Service
@Transactional(readOnly = true)
public class BankAccountService {
    private static final BigDecimal MAX_BALANCE = new BigDecimal("99999999999999999.99");
    private final BankAccountRepository accounts;
    private final BankOperationRepository operations;
    private final CustomerGateway customers;
    private final boolean requireIdempotency;
    private final boolean simulated;

    public BankAccountService(BankAccountRepository accounts, BankOperationRepository operations, CustomerGateway customers) {
        this(accounts, operations, customers, false, true);
    }
    @Autowired
    public BankAccountService(BankAccountRepository accounts, BankOperationRepository operations, CustomerGateway customers,
                              @Value("${app.security.enabled:true}") boolean requireIdempotency, @Value("${app.data.simulated:false}") boolean simulated) {
        this.accounts = accounts;
        this.operations = operations;
        this.customers = customers;
        this.requireIdempotency = requireIdempotency;
        this.simulated = simulated;
    }
    public List<AccountResponse> findAll(Long customerId) {
        return findAll(customerId, false);
    }
    public List<AccountResponse> findAll(Long customerId, boolean includeClosed) {
        var result = customerId == null ? accounts.findAll(Sort.by("createdAt"))
                : accounts.findByCustomerIdOrderByCreatedAtAsc(customerId);
        return result.stream().filter(item -> includeClosed || item.getClosedAt() == null).map(AccountResponse::from).toList();
    }
    public AccountResponse findById(String id) { return AccountResponse.from(findAccount(id)); }
    public BalanceResponse balance(String id) {
        return new BalanceResponse(id, findAccount(id).getBalance(), "MAD", simulated);
    }
    public List<OperationResponse> history(String id, int page, int size) {
        accounts.findById(id).orElseThrow(() -> missing(id));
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
        ensureOpen(account);
        return AccountResponse.from(account);
    }
    @Transactional
    public void delete(String id) {
        BankAccount account = lockAccount(id);
        if (account.getBalance().signum() != 0)
            throw new BankingException(HttpStatus.CONFLICT, "Le solde doit etre nul avant la cloture du compte.");
        ensureOpen(account);
        account.setClosedAt(Instant.now());
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        account.setClosedBy(authentication == null ? "system" : authentication.getName());
    }
    @Transactional
    public OperationResponse operate(String id, BigDecimal amount, OperationType type) {
        return operate(id, amount, type, null, null);
    }
    @Transactional
    public OperationResponse operate(String id, BigDecimal amount, OperationType type, String requestKey, String description) {
        validateAmount(amount); validateKey(requestKey);
        // Le verrou SQL serialise les ecritures concurrentes sur un meme compte.
        BankAccount account = lockAccount(id);
        if (requestKey != null) {
            var previous = operations.findByRequestKey(requestKey);
            if (previous.isPresent()) {
                var operation = previous.get();
                if (!operation.getBankAccount().getId().equals(id) || operation.getType() != type || operation.getAmount().compareTo(amount) != 0 || !Objects.equals(operation.getDescription(), description))
                    throw new BankingException(HttpStatus.CONFLICT, "Cette cle d'operation a deja ete utilisee pour une autre demande.");
                return OperationResponse.from(operation);
            }
        }
        ensureOpen(account);
        BigDecimal newBalance = type == OperationType.CREDIT ? account.getBalance().add(amount) : account.getBalance().subtract(amount);
        if (newBalance.signum() < 0) throw new BankingException(HttpStatus.CONFLICT, "Solde insuffisant.");
        if (newBalance.compareTo(MAX_BALANCE) > 0) throw new BankingException(HttpStatus.CONFLICT, "Capacite du solde depassee.");
        account.setBalance(newBalance);
        // Solde et historique sont enregistres dans une seule transaction.
        return OperationResponse.from(operations.save(new BankOperation(account, amount, type, UUID.randomUUID().toString(), requestKey, description, null)));
    }
    @Transactional
    public TransferResponse transfer(TransferRequest request, String requestKey) {
        validateAmount(request.amount()); validateKey(requestKey);
        if (request.sourceAccountId().equals(request.targetAccountId())) throw new IllegalArgumentException("Deux comptes differents sont requis.");
        var ids = new ArrayList<>(List.of(request.sourceAccountId(), request.targetAccountId())); Collections.sort(ids);
        var first = lockAccount(ids.get(0)); var second = lockAccount(ids.get(1));
        var source = first.getId().equals(request.sourceAccountId()) ? first : second;
        var target = first == source ? second : first;
        if (requestKey != null) {
            var previous = operations.findByRequestKey(requestKey + ":out");
            if (previous.isPresent()) {
                var debit = previous.get();
                if (!debit.getBankAccount().getId().equals(source.getId()) || !Objects.equals(debit.getCounterpartyAccountId(), target.getId()) || debit.getAmount().compareTo(request.amount()) != 0 || !Objects.equals(debit.getDescription(), request.description()))
                    throw new BankingException(HttpStatus.CONFLICT, "Cette cle de virement a deja ete utilisee.");
                var credit = operations.findByRequestKey(requestKey + ":in").orElseThrow();
                return new TransferResponse(debit.getReference(), OperationResponse.from(debit), OperationResponse.from(credit));
            }
        }
        ensureOpen(source); ensureOpen(target);
        if (source.getBalance().compareTo(request.amount()) < 0) throw new BankingException(HttpStatus.CONFLICT, "Solde insuffisant pour ce virement.");
        if (target.getBalance().add(request.amount()).compareTo(MAX_BALANCE) > 0) throw new BankingException(HttpStatus.CONFLICT, "Plafond du compte destinataire depasse.");
        source.setBalance(source.getBalance().subtract(request.amount())); target.setBalance(target.getBalance().add(request.amount()));
        String reference = UUID.randomUUID().toString();
        var debit = operations.save(new BankOperation(source, request.amount(), OperationType.DEBIT, reference, requestKey == null ? null : requestKey + ":out", request.description(), target.getId()));
        var credit = operations.save(new BankOperation(target, request.amount(), OperationType.CREDIT, reference, requestKey == null ? null : requestKey + ":in", request.description(), source.getId()));
        return new TransferResponse(reference, OperationResponse.from(debit), OperationResponse.from(credit));
    }
    public List<OperationResponse> audit() { return operations.findAll(PageRequest.of(0, 200, Sort.by(Sort.Direction.DESC, "operationDate", "id"))).stream().map(OperationResponse::from).toList(); }
    private void validateAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2 || amount.compareTo(MAX_BALANCE) > 0) throw new IllegalArgumentException("Montant invalide");
    }
    private void validateKey(String key) {
        if (key == null && !requireIdempotency) return;
        if (key == null || !key.matches("[A-Za-z0-9_-]{16,80}")) throw new IllegalArgumentException("En-tete Idempotency-Key requis (16 a 80 caracteres).");
    }
    private void ensureOpen(BankAccount account) {
        if (account.getClosedAt() != null) throw new BankingException(HttpStatus.CONFLICT, "Ce compte est cloture. Son historique est conserve.");
    }
    private BankAccount findAccount(String id) {
        return accounts.findById(id).filter(item -> item.getClosedAt() == null).orElseThrow(() -> missing(id));
    }
    private BankAccount lockAccount(String id) {
        return accounts.findByIdForUpdate(id).orElseThrow(() -> missing(id));
    }
    private BankingException missing(String id) { return new BankingException(HttpStatus.NOT_FOUND, "Compte introuvable : " + id); }
}
