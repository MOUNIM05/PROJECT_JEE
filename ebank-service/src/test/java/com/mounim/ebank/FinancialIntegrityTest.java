package com.mounim.ebank;

import com.mounim.ebank.client.*;
import com.mounim.ebank.dto.*;
import com.mounim.ebank.entity.*;
import com.mounim.ebank.exception.BankingException;
import com.mounim.ebank.repository.*;
import com.mounim.ebank.service.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest @ActiveProfiles("test")
class FinancialIntegrityTest {
    @Autowired BankAccountService service;
    @Autowired BankAccountRepository accounts;
    @Autowired BankOperationRepository operations;
    @MockitoBean CustomerGateway customers;
    @BeforeEach void clear() {
        operations.deleteAll(); accounts.deleteAll();
        when(customers.resolve(1L)).thenReturn(new CustomerLookup(1L,"AVAILABLE",new Customer(1L,"Client","client@example.test"),"OK"));
    }
    String create() { return service.create(new CreateAccountRequest(AccountType.CURRENT, 1L)).id(); }
    BigDecimal amount(String value) { return new BigDecimal(value); }
    @Test void concurrentRetryCreditsOnlyOnceAndRejectsChangedPayload() throws Exception {
        String id = create(), key = UUID.randomUUID().toString();
        var executor = Executors.newFixedThreadPool(4);
        try {
            var calls = new ArrayList<Future<OperationResponse>>();
            for (int n=0;n<8;n++) calls.add(executor.submit(() -> service.operate(id, amount("100.00"), OperationType.CREDIT, key, "Versement")));
            var ids = new HashSet<Long>(); for (var call : calls) ids.add(call.get(15, TimeUnit.SECONDS).id());
            assertThat(ids).hasSize(1); assertThat(service.balance(id).balance()).isEqualByComparingTo("100.00");
            assertThat(service.history(id,0,20)).hasSize(1);
            assertThatThrownBy(() -> service.operate(id,amount("101.00"),OperationType.CREDIT,key,"Versement")).isInstanceOf(BankingException.class);
        } finally { executor.shutdownNow(); }
    }
    @Test void transferIsAtomicReplayableAndRetainsHistoryOnClosure() {
        String from = create(), to = create();
        service.operate(from,amount("100.00"),OperationType.CREDIT);
        var request = new TransferRequest(from,to,amount("40.25"),"Alimentation epargne");
        String key = UUID.randomUUID().toString();
        var first = service.transfer(request,key); var replay = service.transfer(request,key);
        assertThat(first.reference()).isEqualTo(replay.reference());
        assertThat(first.debit().reference()).isEqualTo(first.credit().reference());
        assertThat(first.debit().counterpartyAccountId()).isEqualTo(to);
        assertThat(service.balance(from).balance()).isEqualByComparingTo("59.75");
        assertThat(service.balance(to).balance()).isEqualByComparingTo("40.25");
        assertThat(operations.count()).isEqualTo(3);
        assertThatThrownBy(() -> service.transfer(new TransferRequest(from,to,amount("1000"),null),UUID.randomUUID().toString())).isInstanceOf(BankingException.class);
        assertThat(service.balance(from).balance()).isEqualByComparingTo("59.75");
        assertThat(service.balance(to).balance()).isEqualByComparingTo("40.25");
        assertThat(operations.count()).isEqualTo(3);
        service.operate(to,amount("40.25"),OperationType.DEBIT);
        service.delete(to);
        assertThat(service.history(to,0,20)).hasSize(2);
        assertThat(service.findAll(1L)).hasSize(1);
        assertThat(service.findAll(1L,true)).anyMatch(item -> item.id().equals(to) && item.closedAt()!=null);
        assertThatThrownBy(() -> service.operate(to,amount("1"),OperationType.CREDIT)).isInstanceOf(BankingException.class);
    }
    @Test void oppositeTransfersUseStableLockOrderAndConserveTotal() throws Exception {
        String a=create(), b=create();
        service.operate(a,amount("100"),OperationType.CREDIT); service.operate(b,amount("100"),OperationType.CREDIT);
        var executor=Executors.newFixedThreadPool(4);
        try {
            var jobs=new ArrayList<Future<?>>();
            for(int n=0;n<12;n++) { final boolean even=n%2==0; jobs.add(executor.submit(() -> service.transfer(new TransferRequest(even?a:b,even?b:a,amount("1"),"Concurrent"),UUID.randomUUID().toString()))); }
            for(var job:jobs) job.get(20,TimeUnit.SECONDS);
            assertThat(service.balance(a).balance()).isEqualByComparingTo("100");
            assertThat(service.balance(b).balance()).isEqualByComparingTo("100");
            assertThat(operations.count()).isEqualTo(26);
        } finally { executor.shutdownNow(); }
    }
}
