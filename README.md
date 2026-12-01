# saas-billing-chargebee

Reference code for subscription billing in a Spring Boot SaaS, with **Chargebee** for subscriptions, invoices, tax, dunning and billing emails, and **Razorpay** as the payment gateway inside Chargebee.

It's the skeleton of how billing works at [PresenceWave](https://presencewave.com), rewritten without anything product-specific so you can lift the parts you need. The write-up behind it is on the [PresenceWave blog](https://blog.presencewave.com).

It's a starting point to read and adapt, not a library: wire it to your own accounts, authentication and limits.

## The model in one paragraph

You bill the **account**, not each thing it creates. An account has **one Chargebee subscription**: a **plan** that includes some **slots** (seats, domains, projects: whatever you sell), plus an optional **extra-slot add-on**. The product only needs one number from billing, **how many slots the account may use**, and everything else (prices, bundles, promos, renewals, payment, tax, invoices) lives in Chargebee. Every payment screen is a **Chargebee-hosted page**, so card details never reach your servers.

```mermaid
flowchart LR
    Dashboard -- "redirect: checkout, portal, pay now" --> Hosted["Chargebee hosted pages"]
    Hosted --> Razorpay["Razorpay (gateway inside Chargebee)"]
    Chargebee -- "webhook (basic auth)" --> Webhook["/billing/webhooks/chargebee"]
    Webhook --> Sync["BillingSyncService: re-read customer + subscription"]
    Jobs["Nightly reconcile"] --> Sync
    Return["Checkout return"] --> Sync
    Sync --> Table[("account_billing")]
    Sync --> Entitlements["Entitlements.setSlotLimit / setServing (your product)"]
```

## What's in here

| Piece | What it does |
|---|---|
| `chargebee/ChargebeeClient`, `ChargebeeRestClient` | The dozen Chargebee API v2 calls billing needs, over Spring's `RestClient`. No SDK. |
| `catalog/BillingCatalog` | Reads plans from Chargebee and the metadata the app relies on (see below); currency by billing country. |
| `sync/BillingSyncService` | **One code path for every change**: re-reads the customer and subscription from Chargebee, maps the status, counts slots, stores the copy and updates your entitlements. |
| `webhook/` | Basic-auth check (Chargebee doesn't sign webhooks), event dedupe, then "re-sync this customer". |
| `slots/SlotQuote`, `SlotService` | Adding a slot with the first 30 days free: a prorated charge now, or promotional credit, rounded down and with a minimum. |
| `web/BillingService`, `BillingController` | Trial at sign-up, billing details (with GSTIN checks), hosted checkout, plan change, return, portal and pay-now. |
| `india/` | GST place of supply on invoices, GSTIN validation, and the export (zero-rated) mark for customers outside India. Leave it out if you don't sell from India. |
| `jobs/BillingJobs`, `ServingPolicy` | Trial expiry, switching lapsed accounts off after a grace period, and a nightly reconcile. |
| `account/Entitlements` | **The only interface your product implements.** `LoggingEntitlements` is a stand-in. |

## Catalog metadata

The app reads these keys from each item price's metadata in Chargebee, so a new plan, bundle or promo needs no code or deploy:

| Key | Meaning |
|---|---|
| `slots` | Slots one unit gives. Required: prices without it are ignored. |
| `show_in_app` | `true` lists a plan in everyone's plan picker. |
| `offer_to_accounts` | Comma-separated account ids a private plan is offered to (agency deals). |
| `slot_price_id` | The add-on price for extra slots on this plan, instead of the extra-slot price with the same period. |

Example catalog: plan `starter` with prices `starter-usd-monthly` (`{"slots": 1, "show_in_app": true}`) and `starter-usd-yearly`; add-on `extra-slot` with `extra-slot-usd-monthly` and `extra-slot-usd-yearly` (`{"slots": 1}`); the same in INR if you sell in India.

## Account states

```mermaid
stateDiagram-v2
    [*] --> TRIAL: sign up, no card
    TRIAL --> ACTIVE: checkout
    TRIAL --> TRIAL_EXPIRED: trial ends without a plan
    TRIAL_EXPIRED --> ACTIVE: checkout
    ACTIVE --> PAST_DUE: payment failed
    PAST_DUE --> ACTIVE: retry or pay now
    PAST_DUE --> CANCELLED: dunning exhausted
    ACTIVE --> NON_RENEWING: cancelled for end of term
    NON_RENEWING --> ACTIVE: reactivated
    NON_RENEWING --> CANCELLED: term ends
    CANCELLED --> ACTIVE: checkout again
    [*] --> COMPLIMENTARY: MANAGED, INTERNAL or GRANDFATHERED
```

The trial lives in the app (no Chargebee subscription, no card). If the customer subscribes during the trial, the remaining days carry over as Chargebee's `trial_end`, so choosing early costs nothing.

## Running it

You need Java 21, Docker (for Postgres) and a Chargebee **test** site.

```bash
docker compose up -d                 # Postgres on localhost:5432
cp .env.example .env                 # then fill in your test site's values; .env is git-ignored
set -a; . ./.env; set +a
./gradlew bootRun --args='--spring.profiles.active=demo'
```

`./gradlew test` runs the unit tests. They need no database and no Chargebee account.

The `demo` profile reads the account from `X-Demo-Account` / `X-Demo-Email` headers. **It's for local trials only**: in your app, provide a `CurrentAccount` bean from your authentication, and protect `/api/billing/**`.

### Chargebee setup

1. Create a test site and a full-access API key (Settings → API Keys). Put the site name and key in `.env`, never in the code.
2. Create the catalog above (Product Catalog → Plans and Add-ons), with the metadata on each price.
3. Add a webhook endpoint (Settings → Webhooks) pointing at `https://<your-app>/billing/webhooks/chargebee`, with basic-auth credentials you generate. Chargebee doesn't sign webhooks; the credentials are the check.
4. **Turn plan changes off in the portal settings.** The portal keeps the old add-on price on a plan change, so a monthly slot on a yearly plan gets billed twelve times over. Plan changes go through `POST /api/billing/change-plan`, which moves the slots to the new plan's price.
5. Turn add-on quantity changes off in the portal too: slots go through `/api/billing/slots` so the free days apply.

### Razorpay as the gateway

Razorpay is connected **inside Chargebee** (Settings → Payment Gateways). This app never holds Razorpay keys and never sees card data. Ask Razorpay to enable international card payments and recurring payments (card tokenisation) before going live.

- Razorpay can't charge Indian cards in a foreign currency, so customers billed in India pay in INR (`currency-by-country`). The billing country decides, not the browser, and a Chargebee customer stays in one currency once they've paid.
- Indian cards go through RBI's e-mandate: a ₹15,000 ceiling per automatic charge, an OTP when the mandate is set up, and a pre-debit notice about a day before each charge. While that debit is in progress the invoice is unpaid but not failed, so the sync keeps the account `ACTIVE` (`unpaidInvoicesHavePaymentInProgress`).

### India: GST on invoices

If you're registered for GST in India, Chargebee's India tax engine handles CGST/SGST/IGST, but two things need help:

- **Place of supply.** Invoices must show it, and Chargebee doesn't derive it. Create a customer custom field, show it on invoices and put its API name in `PlaceOfSupply.CUSTOM_FIELD`. `IndiaTaxFields` keeps it filled from the billing address: "Maharashtra (27)" or "Outside India (United States)".
- **Exports.** Chargebee applies its export tax (zero-rated supply under a LUT) only to customers marked as located outside India. `IndiaTaxFields` sets and clears that mark from the billing country. The call that sets it, `update_billing_info`, clears every billing field it isn't sent, so the client sends the customer's address and tax number back with it.

Ask the billing details **before** checkout (`PUT /api/billing/details`), so the very first invoice already has the right place of supply, GSTIN and export treatment. Check the setup with your accountant.

## Design choices worth copying

- **Never trust the webhook payload.** Every event becomes "re-sync this customer". Duplicates, retries and out-of-order delivery all end in the same state, and the nightly reconcile catches anything lost.
- **Our own customer ids** (`acct-<accountId>`), so a retried create fails as a duplicate instead of making a second customer, and a checkout whose return you never saw can still be matched.
- **Idempotency keys** on charges and credits, so a double click charges once.
- **Generous rather than exact:** round down to whole units, skip amounts under a minimum, keep a slot even if its small charge fails. It removes a class of support tickets for a few dollars.
- **A kill switch:** `BILLING_MODE=OFF` turns billing off without a deploy; `ALLOWLIST` bills only listed accounts, for a real-money check before launch.
- **Lapsed accounts aren't cut off at once:** an expired trial gets a short grace, an ended plan a longer one, and the dashboard stays open so they can pay and come straight back.

## Not included

Your authentication and user roles, a frontend, emails (Chargebee sends the billing ones), multi-instance job locking (add ShedLock), and an activity feed. The webhook stores no payload, because it holds personal data and the sync doesn't need it.

## License

MIT
