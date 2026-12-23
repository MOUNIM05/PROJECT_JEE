package com.mounim.discovery;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DiscoveryApplicationTest {
    @Autowired TestRestTemplate http;
    @Test void exposesDashboardAndRegistry() {
        assertThat(http.getForEntity("/", String.class).getStatusCode().value()).isEqualTo(200);
        assertThat(http.getForEntity("/eureka/apps", String.class).getStatusCode().value()).isEqualTo(200);
    }
}
