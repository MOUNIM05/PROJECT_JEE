package com.mounim.credit;

import com.mounim.credit.client.CustomerClient;
import com.mounim.credit.dto.CreateCreditRequest;
import com.mounim.credit.dto.CreditDecisionRequest;
import com.mounim.credit.entity.CreditRequest;
import com.mounim.credit.enums.CreditChannel;
import com.mounim.credit.enums.CreditStatus;
import com.mounim.credit.exception.CreditException;
import com.mounim.credit.repository.CreditRequestRepository;
import com.mounim.credit.repository.OutboxRepository;
import com.mounim.credit.service.CreditRequestService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CreditRequestServiceTest {
    private static final Instant NOW = Instant.parse("2026-04-05T12:00:00Z");
    private final CreditRequestRepository repository = mock(CreditRequestRepository.class);
    private final CustomerClient customers = mock(CustomerClient.class);
    private final CreditRequestService service = new CreditRequestService(repository, mock(OutboxRepository.class), customers, Clock.fixed(NOW, ZoneOffset.UTC));
    private final CreateCreditRequest input = new CreateCreditRequest(new BigDecimal("100.10"), 6, null);

    @Test
    void rejectsMismatchedCustomerBeforeWriting() {
        when(customers.findById(30L)).thenReturn(new CustomerClient.Customer(31L));
        assertThatThrownBy(() -> service.create(30L, input, CreditChannel.ANGULAR))
                .isInstanceOfSatisfying(CreditException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verifyNoInteractions(repository);
    }

    @Test
    void assignsUniqueReferencesAndPendingStatus() {
        when(customers.findById(30L)).thenReturn(new CustomerClient.Customer(30L));
        when(repository.save(any(CreditRequest.class))).thenAnswer(call -> call.getArgument(0));
        var first = service.create(30L, input, CreditChannel.ANGULAR);
        var second = service.create(30L, input, CreditChannel.TELEGRAM);
        assertThat(first.reference()).startsWith("CR-").isNotEqualTo(second.reference());
        assertThat(first.status()).isEqualTo(CreditStatus.EN_ATTENTE);
        assertThat(second.channel()).isEqualTo(CreditChannel.TELEGRAM);
        assertThat(first.submittedAt()).isEqualTo(NOW);
    }

    @Test
    void ensuresNonnegativeDelayWhenClockMovesBackwards() {
        var saved = new CreditRequest("CR-test", 30L, input.amount(), 6, CreditChannel.ANGULAR, NOW.plusSeconds(1));
        when(repository.findForDecision("CR-test")).thenReturn(Optional.of(saved));
        var decided = service.decide("CR-test", CreditStatus.REFUSEE, new CreditDecisionRequest("Motif"), "advisor");
        assertThat(decided.decidedAt()).isEqualTo(saved.getSubmittedAt());
    }
}
