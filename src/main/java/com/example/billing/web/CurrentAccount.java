package com.example.billing.web;

/**
 * The signed-in account, from your own authentication. Billing endpoints must only ever act on the caller's account, and only for users allowed
 * to manage billing. Provide a bean backed by your security context; {@link DemoCurrentAccount} exists for local trials only.
 */
public interface CurrentAccount {

  String accountId();

  String email();
}
