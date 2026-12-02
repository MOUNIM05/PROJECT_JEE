package com.mounim.ebank.client;
import feign.Retryer;
import feign.codec.ErrorDecoder;
import org.springframework.context.annotation.Bean;

// Configuration limitee a CustomerClient (pas de @Configuration globale).
public class CustomerFeignConfiguration {
    @Bean Retryer neverRetry() { return Retryer.NEVER_RETRY; }
    @Bean ErrorDecoder customerErrorDecoder() {
        var decoder = new ErrorDecoder.Default();
        return (key, response) -> response.status() == 404 ? new CustomerMissingException()
                : decoder.decode(key, response);
    }
}
