# Payment offers and discounts

## Optional Compose binding in v2.29.0

Add `com.github.karsonluos.agame-common:paywallui:v2.29.0` for `com.robining.games.paywallui.BoundPaywallDialog`. It exports `:ipay` and `:sportui`. Keep the billing provider in the app. Remember one `PaywallSession` per dialog and pass the entitlement flow, benefits, strings, price format resources and dismissal callback. The binding loads prices, handles purchases and distinguishes restored access, empty results and failures. Use a `FragmentActivity` for checkout. Only pass `true` to the gate on explicit dismissal.

## PaywallSession in v2.28.0

Create a session for each screen with `PaywallSession(manager, preferDiscount = true)`. Call `load()` once, render `state.value.price` and disable conflicting actions while `state.value.busy`. Use `buy(activity, notify)` to send the displayed offer token and `restore(notify)` to refresh purchases. A successful restore query may return no purchases. Read the manager’s entitlement before showing a success message.

Only a confirmed order emits `PURCHASED`. The optional `onPurchaseConfirmed` callback may run after screen disposal. Avoid strong Activity references. Use the manager’s entitlement flow for access. `PaywallPrice.originalPrice()` requires a valid percentage and currency amount. A missing discount returns null.

`sportcore` (v2.3.0) accepts the host's entitlement and counter for access decisions.
Continue to use `ipay` for purchases and restoration. `SportProfile` neither verifies orders nor stores grants.

In v2.5.0 the shared altitude screen can show an upgrade dialog for manual queries. Check live entitlement before each request. Charge non-members only on the latest successful result. Do not grant a balance on first launch.

`IPay.IProductDetail.offers` is the cross-channel source of selectable purchase
options. Every payment implementation should return at least one
`IPay.PayOffer` when a product can be purchased, including channels that do not
support promotions.

```kotlin
val detail = pay.queryDetail(product).getOrThrow() ?: return
val offer = detail.offers.firstOrNull() ?: return
pay.startPay(activity, product, offer)
```

For a product detail shown in an existing UI, `ProductDetail.priceWithUnit` and
`SubProductDetail.pricePhases` remain available as the default offer's display
data. New UI should render `offers` so the player can select a plan or discount.

## Provider mapping

- Google Play Billing: every eligible subscription base plan or subscription
  offer is returned separately. One-time purchase options and discounts are also
  returned separately. Each offer's opaque token is passed to the billing flow.
- Xiaomi IAP (`:mipay`) and Honor IAP (`:honorpay`): map store-configured one-time (and Honor subscription) products into `IPay.PayOffer` with provider-owned `PayToken`, populating `Discount` when original price exceeds current price.
- Channels without native discount APIs: return one `OfferKind.REGULAR` offer
  with their normal checkout token.
- Channels with coupons, campaigns, introductory prices, rentals, or preorders:
  return one offer per eligible option, populate `offerId`, `tags`,
  `pricePhases`, and optional `discount` information, and keep the provider
  checkout payload in `PayOffer.token`.

`PayOffer.token` uses the opaque `IPay.PayToken` marker interface. The abstract
library never assumes a Google Play class, so providers such as Huawei IAP,
Samsung Galaxy Store, Amazon Appstore, or a server-hosted checkout can implement
the same contract with compile-time token type safety.
