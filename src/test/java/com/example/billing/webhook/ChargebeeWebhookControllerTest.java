package com.example.billing.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import com.example.billing.TestData;
import org.junit.jupiter.api.Test;

class ChargebeeWebhookControllerTest {

  private final ChargebeeWebhookController controller = new ChargebeeWebhookController(TestData.properties(), mock(ChargebeeWebhookService.class));

  private static String basic(String credentials) {
    return "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void isAuthorized_WithConfiguredCredentials_ReturnsTrue() {
    assertThat(controller.isAuthorized(basic("hook-user:hook-pass"))).isTrue();
  }

  @Test
  void isAuthorized_WithWrongOrMissingCredentials_ReturnsFalse() {
    assertThat(controller.isAuthorized(basic("hook-user:wrong"))).isFalse();
    assertThat(controller.isAuthorized(null)).isFalse();
    assertThat(controller.isAuthorized("Bearer x")).isFalse();
  }

  @Test
  void receive_WithWrongCredentials_Returns401() {
    assertThat(controller.receive(basic("x:y"), "{}").getStatusCode().value()).isEqualTo(401);
  }
}
