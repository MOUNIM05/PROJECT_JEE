package com.mounim.project_jee_customerservice.exception;
public class CustomerNotFoundException extends RuntimeException {
    public CustomerNotFoundException(Long id) { super("Client introuvable : " + id); }
}
