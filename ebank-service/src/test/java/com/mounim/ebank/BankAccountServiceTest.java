package com.mounim.ebank;

import com.mounim.ebank.entity.*;
import com.mounim.ebank.exception.BankingException;
import com.mounim.ebank.repository.*;
import com.mounim.ebank.service.BankAccountService;
import com.mounim.ebank.service.CustomerGateway;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BankAccountServiceTest {
    @Test
    void insufficientBalanceNeverWritesHistory() {
        var accounts = mock(BankAccountRepository.class);
        var operations = mock(BankOperationRepository.class);
        var account = new BankAccount("demo", AccountType.CURRENT, 1L);
        when(accounts.findByIdForUpdate("demo")).thenReturn(Optional.of(account));
        var service = new BankAccountService(accounts, operations, mock(CustomerGateway.class));
        assertThrows(BankingException.class, () -> service.operate("demo", new BigDecimal("1.00"), OperationType.DEBIT));
        assertEquals(0, account.getBalance().signum());
        verifyNoInteractions(operations);
    }
}
