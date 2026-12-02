package com.mounim.ebank;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mounim.ebank.repository.*;
import com.mounim.ebank.service.CustomerGateway;
import com.mounim.ebank.client.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class BankingApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired BankOperationRepository operations;
    @Autowired BankAccountRepository accounts;
    @MockitoBean CustomerGateway customers;
    @BeforeEach void clear() {
        operations.deleteAll(); accounts.deleteAll();
        when(customers.resolve(1L)).thenReturn(new CustomerLookup(1L, "AVAILABLE", new Customer(1L, "Demo", "demo@example.test"), "OK"));
    }
    private String create() throws Exception {
        String body = mvc.perform(post("/accounts").contentType("application/json")
                .content("{\"type\":\"CURRENT\",\"customerId\":1}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("id").asText();
    }
    @Test
    void crudAndAtomicOperations() throws Exception {
        String id = create();
        mvc.perform(get("/accounts").param("customerId", "1")).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(put("/accounts/{id}", id).contentType("application/json").content("{\"type\":\"SAVING\"}"))
                .andExpect(jsonPath("$.type").value("SAVING"));
        mvc.perform(post("/accounts/{id}/credit", id).contentType("application/json").content("{\"amount\":100.25}"))
                .andExpect(status().isOk());
        mvc.perform(post("/accounts/{id}/debit", id).contentType("application/json").content("{\"amount\":10.25}"))
                .andExpect(status().isOk());
        mvc.perform(post("/accounts/{id}/debit", id).contentType("application/json").content("{\"amount\":100}"))
                .andExpect(status().isConflict());
        mvc.perform(get("/accounts/{id}/balance", id)).andExpect(jsonPath("$.balance").value(90.0));
        mvc.perform(get("/accounts/{id}/operations", id)).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(delete("/accounts/{id}", id)).andExpect(status().isConflict());
        mvc.perform(post("/accounts/{id}/debit", id).contentType("application/json").content("{\"amount\":90}"));
        mvc.perform(delete("/accounts/{id}", id)).andExpect(status().isNoContent());
        mvc.perform(get("/accounts/{id}", id)).andExpect(status().isNotFound());
    }
    @Test
    void rejectsInvalidAmountsAndPagination() throws Exception {
        String id = create();
        for (String amount : new String[]{"0", "-1", "1.001", "null"}) {
            mvc.perform(post("/accounts/{id}/credit", id).contentType("application/json")
                    .content("{\"amount\":" + amount + "}")).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/accounts/{id}/operations", id).param("size", "101")).andExpect(status().isBadRequest());
        mvc.perform(get("/accounts/{id}/operations", id)).andExpect(jsonPath("$.length()").value(0));
    }
}
