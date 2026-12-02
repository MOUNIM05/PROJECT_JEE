package com.mounim.project_jee_customerservice.service;

import com.mounim.project_jee_customerservice.dto.CustomerRequest;
import com.mounim.project_jee_customerservice.entity.Customer;
import com.mounim.project_jee_customerservice.exception.*;
import com.mounim.project_jee_customerservice.repository.CustomerRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class CustomerService {
    private final CustomerRepository repository;
    public CustomerService(CustomerRepository repository) { this.repository = repository; }
    public List<Customer> findAll() { return repository.findAll(Sort.by("id")); }
    public Customer findById(Long id) {
        return repository.findById(id).orElseThrow(() -> new CustomerNotFoundException(id));
    }
    @Transactional
    public Customer create(CustomerRequest request) {
        String email = normalizeEmail(request.email());
        if (repository.existsByEmail(email)) throw new DuplicateEmailException();
        return repository.save(new Customer(request.name().strip(), email));
    }
    @Transactional
    public Customer update(Long id, CustomerRequest request) {
        Customer customer = findById(id);
        String email = normalizeEmail(request.email());
        if (repository.existsByEmailAndIdNot(email, id)) throw new DuplicateEmailException();
        customer.setName(request.name().strip());
        customer.setEmail(email);
        return repository.save(customer);
    }
    @Transactional
    public void delete(Long id) { repository.delete(findById(id)); }
    private String normalizeEmail(String email) { return email.strip().toLowerCase(Locale.ROOT); }
}
