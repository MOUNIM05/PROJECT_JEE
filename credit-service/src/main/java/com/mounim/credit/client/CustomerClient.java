package com.mounim.credit.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.mounim.security.KeyFiles;
import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "customer-service", url = "${app.customer.url:}",
        configuration = CustomerClient.InternalCredential.class)
public interface CustomerClient {
    @GetMapping("/customers/{id}")
    Customer findById(@PathVariable("id") Long id);

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Customer(Long id) { }

    class InternalCredential {
        @Bean
        RequestInterceptor customerCredential(@Value("${app.keys-dir}") String directory) {
            String secret = KeyFiles.internalToken(directory);
            return request -> request.header("X-Internal-Token", secret);
        }
    }
}
