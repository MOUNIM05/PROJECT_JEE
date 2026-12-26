package com.mounim.ebank.service;

import com.mounim.ebank.dto.StatementResponse;
import com.mounim.ebank.entity.*;
import com.mounim.ebank.repository.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StatementService {
    private final BankAccountRepository accounts;
    private final BankOperationRepository operations;

    public StatementService(BankAccountRepository accounts, BankOperationRepository operations) {
        this.accounts = accounts; this.operations = operations;
    }

    @Transactional(readOnly = true)
    public List<StatementResponse> forCustomer(Long customerId, YearMonth month) {
        Instant start = month.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        var since = operations.findSince(customerId, start);
        return accounts.findByCustomerIdOrderByCreatedAtAsc(customerId).stream()
                .filter(account -> account.getCreatedAt().isBefore(end))
                .map(account -> statement(account, month, end, since.stream()
                        .filter(operation -> operation.getBankAccount().getId().equals(account.getId())).toList()))
                .toList();
    }

    // Le solde actuel fait foi : on retire les ecritures posterieures pour retrouver les soldes du mois.
    private static StatementResponse statement(BankAccount account, YearMonth month, Instant end, List<BankOperation> since) {
        var inMonth = since.stream().filter(operation -> operation.getOperationDate().isBefore(end)).toList();
        var later = since.stream().filter(operation -> !operation.getOperationDate().isBefore(end)).toList();
        BigDecimal credits = total(inMonth, OperationType.CREDIT), debits = total(inMonth, OperationType.DEBIT);
        BigDecimal closing = account.getBalance().subtract(total(later, OperationType.CREDIT)).add(total(later, OperationType.DEBIT));
        return new StatementResponse(account.getId(), account.getType().name(), month.toString(), "MAD",
                closing.subtract(credits).add(debits), credits, debits, closing, inMonth.stream().map(StatementResponse.Line::from).toList());
    }

    private static BigDecimal total(List<BankOperation> operations, OperationType type) {
        return operations.stream().filter(operation -> operation.getType() == type).map(BankOperation::getAmount)
                .reduce(new BigDecimal("0.00"), BigDecimal::add);
    }
}
