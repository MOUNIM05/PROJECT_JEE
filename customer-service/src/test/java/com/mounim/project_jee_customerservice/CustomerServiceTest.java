package com.mounim.project_jee_customerservice;

import com.mounim.project_jee_customerservice.dto.CustomerRequest;
import com.mounim.project_jee_customerservice.exception.DuplicateEmailException;
import com.mounim.project_jee_customerservice.repository.CustomerRepository;
import com.mounim.project_jee_customerservice.service.CustomerService;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerServiceTest {
    @Test
    void duplicateEmailDoesNotWrite() {
        var repository = mock(CustomerRepository.class);
        when(repository.existsByEmail("alice@example.test")).thenReturn(true);
        var service = new CustomerService(repository);
        assertThrows(DuplicateEmailException.class,
                () -> service.create(new CustomerRequest("Alice", "ALICE@example.test")));
        verify(repository, never()).save(any());
    }
}
