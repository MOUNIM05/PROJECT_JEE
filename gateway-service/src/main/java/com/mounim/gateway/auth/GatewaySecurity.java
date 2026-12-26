package com.mounim.gateway.auth;

import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.security.authentication.*;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.web.server.*;
import org.springframework.security.web.server.authentication.logout.*;
import org.springframework.security.web.server.context.WebSessionServerSecurityContextRepository;
import org.springframework.web.server.*;
import reactor.core.publisher.Mono;

@Configuration
@EnableWebFluxSecurity
public class GatewaySecurity {
    static final String SESSION_ACCOUNT = GatewaySecurity.class.getName() + ".sessionAccount";

    @Bean @ConditionalOnProperty(name="app.security.enabled", havingValue="false")
    SecurityWebFilterChain isolatedTests(ServerHttpSecurity http) {
        return http.csrf(csrf -> csrf.disable()).authorizeExchange(auth -> auth.anyExchange().permitAll()).build();
    }
    @Bean @ConditionalOnProperty(name="app.security.enabled", havingValue="true", matchIfMissing=true)
    ReactiveUserDetailsService userDetails(UserStore users) {
        return email -> AuthController.blocking(() -> users.find(email).orElseThrow(() -> new UsernameNotFoundException("Identifiants incorrects.")))
                .map(user -> User.withUsername(user.email()).password(user.passwordHash()).roles(user.role())
                        .disabled(!user.enabled()).accountLocked(user.lockedUntil() > System.currentTimeMillis()).build());
    }
    @Bean @ConditionalOnProperty(name="app.security.enabled", havingValue="true", matchIfMissing=true)
    SecurityWebFilterChain secured(ServerHttpSecurity http, UserStore users, ReactiveUserDetailsService details) {
        var delegate = new UserDetailsRepositoryReactiveAuthenticationManager(details);
        delegate.setPasswordEncoder(users.encoder());
        ReactiveAuthenticationManager manager = authentication -> delegate.authenticate(authentication)
                .flatMap(result -> AuthController.blocking(() -> { users.loginSuccess(result.getName()); return result; }))
                .onErrorResume(AuthenticationException.class, failure -> AuthController.blocking(() -> { users.loginFailure(authentication.getName()); return false; }).then(Mono.error(failure)));
        WebFilter activeSessions = (exchange, chain) -> exchange.getPrincipal().cast(Authentication.class)
                .map(Optional::of).defaultIfEmpty(Optional.empty()).flatMap(principal -> {
                    if (principal.isEmpty() || principal.get() instanceof AnonymousAuthenticationToken) return chain.filter(exchange);
                    return AuthController.blocking(() -> users.find(principal.get().getName()))
                            .flatMap(found -> exchange.getSession().flatMap(session -> {
                                if (found.isEmpty() || !found.get().enabled() || !Objects.equals(session.getAttribute("securityVersion"), found.get().version()))
                                    return session.invalidate().then(json(exchange, HttpStatus.UNAUTHORIZED, "Session expiree. Reconnectez-vous."));
                                exchange.getAttributes().put(SESSION_ACCOUNT, found.get());
                                return chain.filter(exchange);
                            }));
                });
        return http.securityContextRepository(new WebSessionServerSecurityContextRepository())
                .authorizeExchange(auth -> auth
                        .pathMatchers("/", "/index.html", "/assets/**", "/auth/state", "/auth/setup", "/auth/login", "/actuator/health").permitAll()
                        .pathMatchers("/auth/users", "/auth/users/**", "/auth/audit", "/accounts/audit").hasRole("ADMIN")
                        .pathMatchers(HttpMethod.POST, "/credits").hasRole("CLIENT")
                        .pathMatchers(HttpMethod.GET, "/credits/my-requests").hasRole("CLIENT")
                        .pathMatchers(HttpMethod.GET, "/credits", "/credits/dashboard").hasRole("CONSEILLER")
                        .pathMatchers(HttpMethod.GET, "/credits/*").hasAnyRole("CLIENT", "CONSEILLER")
                        .pathMatchers(HttpMethod.PATCH, "/credits/*/accept", "/credits/*/reject").hasRole("CONSEILLER")
                        .pathMatchers("/credits", "/credits/**").denyAll()
                        .pathMatchers("/telegram/**", "/notifications", "/notifications/**", "/accounts/my-statements").denyAll() // Reserve aux jetons Keycloak.
                        .pathMatchers(HttpMethod.GET, "/**").hasAnyRole("ADMIN", "OPERATOR", "VIEWER")
                        .pathMatchers(HttpMethod.POST, "/auth/logout", "/auth/password").authenticated()
                        .pathMatchers(HttpMethod.POST, "/chat").hasAnyRole("ADMIN", "OPERATOR", "VIEWER")
                        .anyExchange().hasAnyRole("ADMIN", "OPERATOR"))
                .formLogin(form -> form.loginPage("/auth/login").authenticationManager(manager)
                        .authenticationSuccessHandler((exchange, authentication) -> AuthController.blocking(() -> users.find(authentication.getName()).orElseThrow())
                                .flatMap(user -> exchange.getExchange().getSession().flatMap(session -> { session.getAttributes().put("securityVersion", user.version()); return json(exchange.getExchange(), HttpStatus.OK, "Connexion etablie."); })))
                        .authenticationFailureHandler((exchange, error) -> json(exchange.getExchange(), HttpStatus.UNAUTHORIZED, "Identifiants incorrects ou compte temporairement verrouille.")))
                .logout(logout -> logout.logoutUrl("/auth/logout")
                        .logoutHandler(new DelegatingServerLogoutHandler(new SecurityContextServerLogoutHandler(), new WebSessionServerLogoutHandler()))
                        .logoutSuccessHandler((exchange, authentication) -> json(exchange.getExchange(), HttpStatus.OK, "Deconnexion effectuee.")))
                .exceptionHandling(errors -> errors.authenticationEntryPoint((exchange, failure) -> json(exchange, HttpStatus.UNAUTHORIZED, "Connectez-vous pour acceder a votre espace."))
                        .accessDeniedHandler((exchange, failure) -> json(exchange, HttpStatus.FORBIDDEN, "Action interdite ou protection de session expiree. Actualisez la page.")))
                .httpBasic(basic -> basic.disable())
                .addFilterBefore(activeSessions, SecurityWebFiltersOrder.AUTHORIZATION)
                .build();
    }
    static Mono<Void> json(ServerWebExchange exchange, HttpStatus status, String detail) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"status\":" + status.value() + ",\"detail\":\"" + detail + "\"}";
        return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(body.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
    }
}
