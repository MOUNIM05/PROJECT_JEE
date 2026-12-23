package com.mounim.ebank.config;
import com.mounim.security.KeyFiles;
import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
@Configuration
@ConditionalOnProperty(name="app.security.enabled", havingValue="true", matchIfMissing=true)
public class InternalClientConfiguration {
    @Bean RequestInterceptor internalCredential(@Value("${app.keys-dir:.local/keys}") String directory) {
        String token = KeyFiles.internalToken(directory);
        return template -> template.header("X-Internal-Token", token);
    }
}
