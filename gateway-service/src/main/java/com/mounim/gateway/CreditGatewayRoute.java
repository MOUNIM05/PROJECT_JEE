package com.mounim.gateway;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class CreditGatewayRoute {
    @Bean
    RouteLocator creditRoutes(RouteLocatorBuilder builder) {
        return builder.routes()
                .route("credits", route -> route.path("/credits", "/credits/**").uri("lb://credit-service"))
                .route("notifications", route -> route.path("/notifications", "/notifications/**").uri("lb://notification-service"))
                .build();
    }
}
