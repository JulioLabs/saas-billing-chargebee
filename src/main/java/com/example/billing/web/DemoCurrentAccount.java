package com.example.billing.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

/**
 * Takes the account from request headers. <strong>Local trials only</strong> (profile {@code demo}): anyone could claim any account this way.
 * Without the profile no {@link CurrentAccount} exists and the app refuses to start until you provide one.
 */
@Component
@RequestScope
@Profile("demo")
public class DemoCurrentAccount implements CurrentAccount {

  private final HttpServletRequest request;

  public DemoCurrentAccount(HttpServletRequest request) {
    this.request = request;
  }

  @Override
  public String accountId() {
    return request.getHeader("X-Demo-Account");
  }

  @Override
  public String email() {
    return request.getHeader("X-Demo-Email");
  }
}
