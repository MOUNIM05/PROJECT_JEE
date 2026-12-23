package com.mounim.mcp;
import com.mounim.mcp.client.*;
import com.mounim.mcp.tool.BankingTools;
import feign.FeignException;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class BankingToolsTest {
    @Test void missingAccountNeverReturnsAnInventedBalance() {
        var bank = mock(BankReadClient.class);
        when(bank.balance("missing")).thenThrow(mock(FeignException.NotFound.class));
        var result = new BankingTools(mock(CustomerReadClient.class), bank).getAccountBalance("missing");
        assertThat(result.status()).isEqualTo("NOT_FOUND");
        assertThat(result.data()).isNull();
    }
    @Test void unavailableServiceIsExplicit() {
        var customers = mock(CustomerReadClient.class);
        when(customers.findAll()).thenThrow(mock(FeignException.ServiceUnavailable.class));
        var result = new BankingTools(customers, mock(BankReadClient.class)).getAllCustomers();
        assertThat(result.status()).isEqualTo("UNAVAILABLE");
        assertThat(result.data()).isNull();
    }
}
