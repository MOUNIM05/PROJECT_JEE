package com.mounim.ebank.exception;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.dao.PessimisticLockingFailureException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    ProblemDetail duplicate(Exception exception) { return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Demande deja enregistree ou conflit de donnees. Actualisez l'historique avant de reessayer."); }
    @ExceptionHandler(BankingException.class)
    ProblemDetail banking(BankingException exception) {
        return ProblemDetail.forStatusAndDetail(exception.getStatus(), exception.getMessage());
    }
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class, IllegalArgumentException.class})
    ProblemDetail invalid(Exception exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Requete invalide : montant strictement positif (2 decimales maximum), type et identifiants valides requis.");
    }
    @ExceptionHandler(PessimisticLockingFailureException.class)
    ProblemDetail locked(Exception exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Compte occupe, reessayer l'operation.");
    }
}
