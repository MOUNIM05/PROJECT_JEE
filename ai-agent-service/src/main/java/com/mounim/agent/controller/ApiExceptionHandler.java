package com.mounim.agent.controller;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    ProblemDetail invalid(Exception exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Message obligatoire (2000 caracteres maximum), langue fr/en et identifiants valides requis.");
    }
    @ExceptionHandler(RuntimeException.class)
    ProblemDetail unavailable(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Assistant ou outil indisponible. Aucune donnee bancaire n'a ete inventee. / Assistant or tool unavailable.");
    }
}
