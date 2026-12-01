package com.example.billing.webhook;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;

import com.example.billing.BillingProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receives Chargebee webhooks. Chargebee doesn't sign them; instead the endpoint is configured with basic-auth credentials, checked here in
 * constant time. The path must be public (no session) and excluded from CSRF protection in your security configuration.
 *
 * <p>200 once handled (or irrelevant), 500 when processing failed so Chargebee retries. The nightly reconcile catches anything still missed.
 */
@RestController
public class ChargebeeWebhookController {

  private final BillingProperties properties;
  private final ChargebeeWebhookService service;

  public ChargebeeWebhookController(BillingProperties properties, ChargebeeWebhookService service) {
    this.properties = properties;
    this.service = service;
  }

  @PostMapping("/billing/webhooks/chargebee")
  public ResponseEntity<Map<String, String>> receive(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
        @RequestBody(required = false) String body) {
    if (!isAuthorized(authorization)) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.WWW_AUTHENTICATE, "Basic").build();
    }
    if (properties.isOff()) {
      return ResponseEntity.ok(Map.of("status", "ignored"));
    }
    if (body == null || body.isBlank()) {
      return ResponseEntity.badRequest().build();
    }
    try {
      service.process(body);
      return ResponseEntity.ok(Map.of("status", "processed"));
    } catch (IllegalArgumentException e) {
      return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    } catch (RuntimeException e) {
      return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("error", "processing failed"));
    }
  }

  /** No credentials configured means nothing is accepted. */
  boolean isAuthorized(String authorization) {
    String username = properties.chargebee().webhookUsername();
    String password = properties.chargebee().webhookPassword();
    if (username == null || username.isBlank() || password == null || password.isBlank() || authorization == null
          || !authorization.regionMatches(true, 0, "Basic ", 0, 6)) {
      return false;
    }
    byte[] expected = Base64.getEncoder().encode((username + ":" + password).getBytes(StandardCharsets.UTF_8));
    byte[] actual = authorization.substring(6).trim().getBytes(StandardCharsets.UTF_8);
    return MessageDigest.isEqual(expected, actual);
  }
}
