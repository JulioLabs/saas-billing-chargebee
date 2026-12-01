package com.example.billing.chargebee;

/** A Chargebee API call that failed. Carries the HTTP status and Chargebee's {@code api_error_code} when there was a response. */
public class ChargebeeException extends RuntimeException {

  private final int status;
  private final String apiErrorCode;

  public ChargebeeException(int status, String apiErrorCode, String message) {
    super(message);
    this.status = status;
    this.apiErrorCode = apiErrorCode;
  }

  public int getStatus() {
    return status;
  }

  public String getApiErrorCode() {
    return apiErrorCode;
  }

  public boolean isNotFound() {
    return status == 404 || "resource_not_found".equals(apiErrorCode);
  }

  public boolean isDuplicate() {
    return "duplicate_entry".equals(apiErrorCode);
  }
}
