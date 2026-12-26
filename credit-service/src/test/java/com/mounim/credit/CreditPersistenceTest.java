package com.mounim.credit;

import com.mounim.credit.client.CustomerClient;
import com.mounim.credit.dto.CreateCreditRequest;
import com.mounim.credit.dto.CreditDecisionRequest;
import com.mounim.credit.entity.CreditRequest;
import com.mounim.credit.enums.CreditChannel;
import com.mounim.credit.enums.CreditStatus;
import com.mounim.credit.repository.CreditRequestRepository;
import com.mounim.credit.service.CreditRequestService;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import static org.assertj.core.api.Assertions.assertThat;

class CreditPersistenceTest {
    @TempDir Path directory;

    @Test
    void reopensTheFileDatabaseWithRequestsAndFinalDecisions() {
        String acceptedReference;
        String rejectedReference;
        try (var first = open()) {
            var service = first.getBean(CreditRequestService.class);
            var input = new CreateCreditRequest(new BigDecimal("1900.45"), 12, null);
            acceptedReference = service.create(71L, input, CreditChannel.ANGULAR).reference();
            rejectedReference = service.create(71L, input, CreditChannel.TELEGRAM).reference();
            service.decide(acceptedReference, CreditStatus.ACCEPTEE, new CreditDecisionRequest("Dossier complet"), "advisor-1");
            service.decide(rejectedReference, CreditStatus.REFUSEE, new CreditDecisionRequest("Dossier incomplet"), "advisor-2");
        }

        assertThat(Files.isRegularFile(directory.resolve("credits.mv.db"))).isTrue();
        try (var reopened = open()) {
            var service = reopened.getBean(CreditRequestService.class);
            var accepted = service.find(acceptedReference, 71L);
            var rejected = service.find(rejectedReference, 71L);
            assertThat(accepted.status()).isEqualTo(CreditStatus.ACCEPTEE);
            assertThat(accepted.advisorId()).isEqualTo("advisor-1");
            assertThat(accepted.decisionReason()).isEqualTo("Dossier complet");
            assertThat(accepted.amount()).isEqualByComparingTo("1900.45");
            assertThat(accepted.decidedAt()).isAfterOrEqualTo(accepted.submittedAt());
            assertThat(rejected.status()).isEqualTo(CreditStatus.REFUSEE);
            assertThat(rejected.advisorId()).isEqualTo("advisor-2");
            assertThat(rejected.channel()).isEqualTo(CreditChannel.TELEGRAM);
            assertThat(service.dashboard(null, null).accepted()).isEqualTo(1);
            assertThat(service.dashboard(null, null).rejected()).isEqualTo(1);
        }
    }

    private ConfigurableApplicationContext open() {
        return new SpringApplicationBuilder(PersistenceConfiguration.class).web(WebApplicationType.NONE).run(
                "--spring.datasource.url=jdbc:h2:file:" + directory.resolve("credits").toAbsolutePath() + ";DB_CLOSE_ON_EXIT=FALSE;WRITE_DELAY=0",
                "--spring.jpa.hibernate.ddl-auto=update", "--spring.datasource.hikari.maximum-pool-size=2",
                "--eureka.client.enabled=false", "--spring.main.banner-mode=off", "--logging.level.root=WARN");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = CreditRequest.class)
    @EnableJpaRepositories(basePackageClasses = CreditRequestRepository.class)
    @Import(CreditRequestService.class)
    static class PersistenceConfiguration {
        @Bean Clock clock() { return Clock.systemUTC(); }

        @Bean CustomerClient customerClient() { return CustomerClient.Customer::new; }
    }
}
