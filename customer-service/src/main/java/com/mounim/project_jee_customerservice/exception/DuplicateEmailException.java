package com.mounim.project_jee_customerservice.exception;
public class DuplicateEmailException extends RuntimeException {
    public DuplicateEmailException() { super("Cette adresse email est deja utilisee."); }
}
