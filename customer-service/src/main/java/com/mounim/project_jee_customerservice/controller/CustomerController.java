package com.mounim.project_jee_customerservice.controller;

import com.mounim.project_jee_customerservice.dto.CustomerRequest;
import com.mounim.project_jee_customerservice.entity.Customer;
import com.mounim.project_jee_customerservice.service.CustomerService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/customers")
public class CustomerController {
    private final CustomerService service;
    public CustomerController(CustomerService service) { this.service = service; }
    @GetMapping
    public List<Customer> findAll(@RequestParam(defaultValue="false") boolean includeArchived) { return service.findAll(includeArchived); }
    @PostMapping("/{id}/restore") public Customer restore(@PathVariable Long id) { return service.restore(id); }
    @GetMapping("/{id}")
    public Customer findById(@PathVariable Long id) { return service.findById(id); }
    @PostMapping
    public ResponseEntity<Customer> create(@Valid @RequestBody CustomerRequest request) {
        Customer customer = service.create(request);
        return ResponseEntity.created(URI.create("/customers/" + customer.getId())).body(customer);
    }
    @PutMapping("/{id}")
    public Customer update(@PathVariable Long id, @Valid @RequestBody CustomerRequest request) {
        return service.update(id, request);
    }
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
