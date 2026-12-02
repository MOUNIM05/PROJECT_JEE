package com.mounim.project_jee_customerservice.dto;
import jakarta.validation.constraints.*;

public record CustomerRequest(@NotBlank @Size(max = 100) String name,
                              @NotBlank @Email @Size(max = 254) String email) { }
