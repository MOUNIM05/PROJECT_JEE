package com.mounim.gateway.auth;

import java.nio.file.Path;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;

class UserPersistenceTest {
    @TempDir Path directory;
    UserStore open(String name) {
        var source=new DriverManagerDataSource("jdbc:h2:file:"+directory.resolve(name).toAbsolutePath(),"sa","");
        var store=new UserStore(new JdbcTemplate(source),new TransactionTemplate(new DataSourceTransactionManager(source)));
        store.initialize(); return store;
    }
    @Test void identityPasswordHashAuditAndLockoutSurviveReopeningDatabase() {
        var original=open("identity");
        original.setup("Admin","admin@example.test","Unique-secure-password-42!");
        for(int n=0;n<5;n++)original.loginFailure("admin@example.test");
        var reopened=open("identity");
        assertThat(reopened.needsSetup()).isFalse();
        var account=reopened.find("admin@example.test").orElseThrow();
        assertThat(account.passwordHash()).startsWith("$2a$").doesNotContain("Unique-secure");
        assertThat(reopened.encoder().matches("Unique-secure-password-42!",account.passwordHash())).isTrue();
        assertThat(account.lockedUntil()).isGreaterThan(System.currentTimeMillis());
        assertThat(reopened.auditLog()).hasSize(1);
    }
    @Test void firstAdministratorCannotBeCreatedTwiceOrRemoved()throws Exception {
        var store=open("setup"); var executor=Executors.newFixedThreadPool(2);
        try {
            var a=executor.submit(()->{try{store.setup("A","a@example.test","Unique-secure-password-42!");return true;}catch(ResponseStatusException e){return false;}});
            var b=executor.submit(()->{try{store.setup("B","b@example.test","Unique-secure-password-42!");return true;}catch(ResponseStatusException e){return false;}});
            assertThat((a.get(15,TimeUnit.SECONDS)?1:0)+(b.get(15,TimeUnit.SECONDS)?1:0)).isEqualTo(1);
            assertThat(store.list()).hasSize(1);
            var only=store.list().getFirst();
            assertThatThrownBy(()->store.update(only.get("email").toString(),only.get("id").toString(),"Admin","VIEWER",true,null)).isInstanceOf(ResponseStatusException.class);
        } finally {executor.shutdownNow();}
    }
}
