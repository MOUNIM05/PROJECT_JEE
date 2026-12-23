package com.mounim.ebank.config;

import com.mounim.ebank.entity.*;
import com.mounim.ebank.repository.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;

@Component
@ConditionalOnProperty(name = "app.demo.seed", havingValue = "true")
public class DemoData implements CommandLineRunner {
    private final BankAccountRepository accounts;
    private final BankOperationRepository operations;
    public DemoData(BankAccountRepository accounts, BankOperationRepository operations) {
        this.accounts = accounts; this.operations = operations;
    }
    @Override @Transactional
    public void run(String... args) {
        if (accounts.count() != 0) return;
        seed("DEMO-CURRENT-1", AccountType.CURRENT, 1L, "1000.00");
        seed("DEMO-SAVING-1", AccountType.SAVING, 1L, "2500.00");
        seed("DEMO-CURRENT-2", AccountType.CURRENT, 2L, "500.00");
    }
    private void seed(String id, AccountType type, Long customerId, String balance) {
        var account = new BankAccount(id, type, customerId);
        account.setBalance(new BigDecimal(balance));
        account = accounts.save(account);
        operations.save(new BankOperation(account, account.getBalance(), OperationType.CREDIT));
    }
}
