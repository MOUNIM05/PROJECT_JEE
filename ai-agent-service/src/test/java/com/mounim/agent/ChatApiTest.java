package com.mounim.agent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mounim.agent.mcp.McpToolClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"eureka.client.enabled=false", "app.ai.mode=demo", "app.security.enabled=false"})
@AutoConfigureMockMvc
class ChatApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean McpToolClient tools;
    @Test void startsWithoutApiKeyAndConsultsCustomers() throws Exception {
        when(tools.call(anyString(), anyMap())).thenReturn(mapper.readTree("{\"status\":\"AVAILABLE\",\"data\":[]}"));
        mvc.perform(post("/chat").contentType("application/json").content("{\"message\":\"Affiche la liste des clients\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("demo"))
                .andExpect(jsonPath("$.tool").value("getAllCustomers"));
    }
    @Test void validatesMessage() throws Exception {
        mvc.perform(post("/chat").contentType("application/json").content("{\"message\":\"\"}"))
                .andExpect(status().isBadRequest());
    }
}
