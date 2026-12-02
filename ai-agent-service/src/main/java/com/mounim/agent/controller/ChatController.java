package com.mounim.agent.controller;
import com.mounim.agent.dto.*;
import com.mounim.agent.service.ChatService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
public class ChatController {
    private final ChatService service;
    public ChatController(ChatService service) { this.service = service; }
    @PostMapping("/chat")
    public ChatResponse chat(@Valid @RequestBody ChatRequest request) { return service.chat(request); }
}
