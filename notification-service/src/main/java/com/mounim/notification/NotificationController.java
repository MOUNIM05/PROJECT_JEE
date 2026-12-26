package com.mounim.notification;

import java.time.Instant;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Le client est toujours celui du jeton vérifié ; aucun identifiant client n'est accepté en paramètre. */
@RestController
@RequestMapping("/notifications")
class NotificationController {
    private final NotificationRepository notifications;

    NotificationController(NotificationRepository notifications) { this.notifications = notifications; }

    @GetMapping
    PagedModel<Notification.View> list(@AuthenticationPrincipal Jwt token, Pageable page) {
        var ordered = PageRequest.of(page.getPageNumber(), Math.min(page.getPageSize(), 100),
                Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return new PagedModel<>(notifications.findByCustomerId(customer(token), ordered).map(Notification::view));
    }

    @GetMapping("/unread-count")
    Map<String, Long> unread(@AuthenticationPrincipal Jwt token) {
        return Map.of("unread", notifications.countByCustomerIdAndReadAtIsNull(customer(token)));
    }

    @PatchMapping("/{id}/read")
    @Transactional
    public Notification.View read(@PathVariable Long id, @AuthenticationPrincipal Jwt token) {
        var notification = notifications.findByIdAndCustomerId(id, customer(token))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification introuvable."));
        notification.markRead(Instant.now());
        return notification.view();
    }

    @PatchMapping("/read-all")
    @Transactional
    public Map<String, Integer> readAll(@AuthenticationPrincipal Jwt token) {
        return Map.of("updated", notifications.markAllRead(customer(token), Instant.now()));
    }

    private static Long customer(Jwt token) {
        if (token != null && token.getClaims().get("customer_id") instanceof Number id && id.longValue() > 0) return id.longValue();
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Identité non associée à un client EBank.");
    }
}
