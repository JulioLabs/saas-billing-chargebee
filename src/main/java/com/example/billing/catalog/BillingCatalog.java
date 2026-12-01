package com.example.billing.catalog;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.example.billing.BillingProperties;
import com.example.billing.chargebee.ChargebeeClient;
import com.example.billing.chargebee.ChargebeeClient.ItemPrice;
import org.springframework.stereotype.Component;

/**
 * Reads what the app needs from the Chargebee catalog. Pricing lives in Chargebee: a new plan, bundle or promo is a new item price with metadata,
 * and needs no code or deploy. The metadata keys:
 *
 * <ul>
 *   <li>{@code slots}: slots one unit of the price gives (required: prices without it are ignored)</li>
 *   <li>{@code show_in_app}: {@code true} lists a plan in everyone's plan picker</li>
 *   <li>{@code offer_to_accounts}: comma-separated account ids a private plan is offered to (agency deals)</li>
 *   <li>{@code slot_price_id}: the add-on price for extra slots on this plan, instead of the extra-slot price with the same period</li>
 * </ul>
 */
@Component
public class BillingCatalog {

  private final ChargebeeClient chargebee;
  private final BillingProperties properties;

  public BillingCatalog(ChargebeeClient chargebee, BillingProperties properties) {
    this.chargebee = chargebee;
    this.properties = properties;
  }

  /** Slots one unit of this price gives, or null when its metadata has no valid {@code slots}. */
  public static Integer slotsOf(ItemPrice price) {
    Object slots = price.metadata() == null ? null : price.metadata().get("slots");
    if (slots instanceof Number number) {
      return number.intValue() >= 0 ? number.intValue() : null;
    }
    if (slots instanceof String text) {
      try {
        int value = Integer.parseInt(text.trim());
        return value >= 0 ? value : null;
      } catch (NumberFormatException e) {
        return null;
      }
    }
    return null;
  }

  /** Whether a plan price is offered to this account: listed for everyone, or privately for it. */
  public static boolean isOfferedTo(ItemPrice price, String accountId) {
    Map<String, Object> metadata = price.metadata();
    if (slotsOf(price) == null || metadata == null) {
      return false;
    }
    if ("true".equals(String.valueOf(metadata.get("show_in_app")))) {
      return true;
    }
    Object offeredTo = metadata.get("offer_to_accounts");
    if (offeredTo == null || accountId == null) {
      return false;
    }
    List<String> ids = offeredTo instanceof List<?> list ? list.stream().map(String::valueOf).toList()
          : Arrays.stream(String.valueOf(offeredTo).split(",")).map(String::trim).toList();
    return ids.contains(accountId);
  }

  /**
   * The currency a customer billed in this country pays in. Some gateways can't charge domestic cards in a foreign currency (Razorpay and Indian
   * cards, for one), so the billing country decides, not the browser.
   */
  public String currencyForCountry(String country) {
    BillingProperties.Chargebee settings = properties.chargebee();
    if (country != null && settings.currencyByCountry() != null) {
      for (Map.Entry<String, List<String>> entry : settings.currencyByCountry().entrySet()) {
        if (entry.getValue().contains(country.toUpperCase())) {
          return entry.getKey();
        }
      }
    }
    return settings.defaultCurrency();
  }

  /** Monthly and yearly plan prices in this currency offered to the account, cheapest first. */
  public List<ItemPrice> plansFor(String accountId, String currency) {
    return chargebee.listItemPrices("plan", currency, null).stream()
          .filter(price -> isOfferedTo(price, accountId))
          .filter(price -> "month".equals(price.periodUnit()) || "year".equals(price.periodUnit()))
          .sorted((a, b) -> Long.compare(a.price(), b.price()))
          .toList();
  }

  /** The add-on price for extra slots on this plan: its {@code slot_price_id}, or the extra-slot price with the same period and currency. */
  public ItemPrice slotPriceFor(ItemPrice plan) {
    Object named = plan.metadata() == null ? null : plan.metadata().get("slot_price_id");
    if (named != null && !String.valueOf(named).isBlank()) {
      return chargebee.retrieveItemPrice(String.valueOf(named));
    }
    return chargebee.listItemPrices("addon", plan.currency(), properties.chargebee().extraSlotItemId()).stream()
          .filter(price -> Objects.equals(price.periodUnit(), plan.periodUnit()) && price.period() == plan.period())
          .findFirst()
          .orElseThrow(() -> new IllegalStateException("No active extra-slot price for plan " + plan.id()));
  }
}
