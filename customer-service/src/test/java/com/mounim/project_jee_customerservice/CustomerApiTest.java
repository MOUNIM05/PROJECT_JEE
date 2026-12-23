package com.mounim.project_jee_customerservice;

import com.mounim.project_jee_customerservice.repository.CustomerRepository;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CustomerApiTest {
    @Autowired MockMvc mvc;
    @Autowired CustomerRepository repository;
    @Autowired ObjectMapper mapper;
    @BeforeEach void clear() { repository.deleteAll(); }
    @Test
    void completeCrud() throws Exception {
        String body = mvc.perform(post("/customers").contentType("application/json")
                .content("{\"name\":\"Alice\",\"email\":\"ALICE@example.test\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.email").value("alice@example.test"))
                .andReturn().getResponse().getContentAsString();
        long id = mapper.readTree(body).get("id").asLong();
        mvc.perform(get("/customers")).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/customers/{id}", id)).andExpect(status().isOk());
        mvc.perform(put("/customers/{id}", id).contentType("application/json")
                .content("{\"name\":\"Alice Updated\",\"email\":\"alice@example.test\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Alice Updated"));
        mvc.perform(delete("/customers/{id}", id)).andExpect(status().isNoContent());
        mvc.perform(get("/customers/{id}", id)).andExpect(status().isNotFound());
    }
    @Test
    void rejectsInvalidAndDuplicateEmail() throws Exception {
        mvc.perform(post("/customers").contentType("application/json")
                .content("{\"name\":\"\",\"email\":\"incorrect\"}")).andExpect(status().isBadRequest());
        String customer = "{\"name\":\"Alice\",\"email\":\"alice@example.test\"}";
        mvc.perform(post("/customers").contentType("application/json").content(customer)).andExpect(status().isCreated());
        mvc.perform(post("/customers").contentType("application/json").content(customer)).andExpect(status().isConflict());
    }
    @Test
    void exposesOpenApi() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andExpect(jsonPath("$.paths['/customers']").exists());
    }
}
