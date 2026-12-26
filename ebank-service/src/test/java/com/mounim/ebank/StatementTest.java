package com.mounim.ebank;

import com.mounim.ebank.controller.StatementController;
import com.mounim.ebank.entity.*;
import com.mounim.ebank.exception.BankingException;
import com.mounim.ebank.repository.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest @ActiveProfiles("test") @Transactional
class StatementTest {
    @Autowired StatementController statements;
    @Autowired BankAccountRepository accounts;
    @Autowired BankOperationRepository operations;

    @Test void computesMonthlyBalancesOfTheTokenOwnerOnly() {
        var mine = account("STATEMENT-1", 501L, "130.00");
        var other = account("STATEMENT-2", 502L, "999.00");
        operation(mine, "100.00", OperationType.CREDIT, "2026-02-10T10:00:00Z");
        operation(mine, "50.00", OperationType.CREDIT, "2026-03-05T10:00:00Z");
        operation(mine, "30.00", OperationType.DEBIT, "2026-03-31T23:59:59Z");
        operation(mine, "10.00", OperationType.CREDIT, "2026-04-01T00:00:00Z");
        operation(other, "999.00", OperationType.CREDIT, "2026-03-06T10:00:00Z");
        var result = statements.mine(token(501), YearMonth.of(2026, 3));
        assertThat(result).hasSize(1);
        var march = result.getFirst();
        assertThat(march.accountId()).isEqualTo("STATEMENT-1");
        assertThat(march.openingBalance()).isEqualByComparingTo("100");
        assertThat(march.totalCredits()).isEqualByComparingTo("50");
        assertThat(march.totalDebits()).isEqualByComparingTo("30");
        assertThat(march.closingBalance()).isEqualByComparingTo("120");
        assertThat(march.operations()).hasSize(2);
        assertThat(statements.mine(token(501), YearMonth.of(2025, 12))).isEmpty();
        assertThatThrownBy(() -> statements.mine(null, null)).isInstanceOf(BankingException.class);
    }
    private BankAccount account(String id, long customer, String balance) {
        var account = new BankAccount(id, AccountType.CURRENT, customer);
        account.setBalance(new BigDecimal(balance)); account.setCreatedAt(Instant.parse("2026-02-01T00:00:00Z"));
        return accounts.save(account);
    }
    private void operation(BankAccount account, String amount, OperationType type, String date) {
        var operation = new BankOperation(account, new BigDecimal(amount), type);
        ReflectionTestUtils.setField(operation, "operationDate", Instant.parse(date));
        operations.saveAndFlush(operation);
    }
    private static Jwt token(long customer) {
        return Jwt.withTokenValue("t").header("alg", "none").claims(claims -> claims.putAll(Map.of("customer_id", customer))).build();
    }
}
