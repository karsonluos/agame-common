# Google Ad Manager Next-Gen SDK

## Paywall dismissal in v2.29.0

`SportPremiumGateHost` calls `afterManualClose` once when an unpaid user explicitly dismisses a visible paywall. Pass `false` for automatic dismissal. Opening the gate interrupts pending review prompts. The app still checks ad eligibility, cooldown and foreground state before showing an interstitial.

## Compose banners and foreground events in v2.28.0

Add `adsui` for Compose slots. Pass the host’s eligibility decision to `BannerAdPageHost`. Its bottom padding already includes the navigation bar. `InlineBanner` waits for a measured width. Mount the inline slot only when eligible.

Register `com.robining.games.ads.nextgen.AdActivityTracker` once per application. `onAdVisibility` receives start and stop events for Google full-screen ad activities. Use it to interrupt pending review prompts. Set `countAdActivities = false` to exclude ad windows from foreground counting. `onForeground` receives elapsed background milliseconds or null for initial start and configuration changes. The observer does not initiate requests or grant consent.

`iads` provides the provider-neutral ad interface. Both `ads_admob` (legacy) and
`admob_next_gen` (GMA Next-Gen) implement it. The Next-Gen implementation requires
Android `minSdk 24`.

## App setup

```kotlin
import com.robining.games.ads.IAds
import com.robining.games.ads.nextgen.NextGenAdManager

IAds.setProvider(NextGenAdManager)
IAds.preInit(
    application,
    IAds.Config(
        appId = "ca-app-pub-xxxxxxxxxxxxxxxx~yyyyyyyyyy",
        bannerId = "/your/banner",
        interstitialId = "/your/interstitial",
        nativeId = "/your/native",
        openId = "/your/app-open",
        rewardId = "/your/rewarded",
        minIntervalInterstitialAd = 60_000,
        interstitialWithOpenAd = false,
        interstitialWithRewardAd = false,
        setIntervalOnInit = true,
        interstitialAdIgnoreCount = 0,
        minIntervalOpenId = 10_000,
        isValidOpenAdActivity = { activity -> true },
        isPrivacyAgreed = { yourConsentManager.isAgreed() },
        testDeviceIds = if (BuildConfig.DEBUG) listOf("YOUR_TEST_DEVICE_ID") else emptyList(),
    ),
)

// Call manually after user consent is granted.
IAds.ready()
```

`preInit()` only stores configuration and registers process lifecycle/network
observers without depending on `:frame`. It does not initialize or load ads.
Call `IAds.ready()` after user privacy consent. Observe
`NextGenAdManager.initializationState` (read-only `LiveData<State>`) for
`WAITING_FOR_PRIVACY`, `INITIALIZING`, `READY`, or `FAILED`.
`IAds.doOnInitCompleted(...)` now fires only after `MobileAds.initialize(...)` completes.

The App ID belongs to the business application. Do not put it in the library or
hard-code a production ID in source control.

## Legacy feature compatibility

Both providers support the same `IAds` entry points for cached and inline banners,
native ads, interstitial ads, rewarded ads, and app-open ads. The shared API also
keeps the legacy readiness checks, rewarded-ad state, initialization callback,
full-screen watching state, manual app-open switch/show operations, interval and
ignore-count controls, and custom inline-banner targeting through
`IAds.RequestOptions`.

Failed loads are retried after network recovery or when the app returns to the
foreground. Business callbacks are dispatched on the Android main thread.

## Native & banner sizing compliance

- Anchored adaptive banners use standard `AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize` (capped at ≤ 15% of device screen height, minimum 50 dp).
- Native ads include a visible `"Ad"` attribution badge, `AdChoicesView`, and bordered card outline:
  - `IAds.NativeAdSize.Small` renders as a compact horizontal card (~72–88 dp, no large vertical `MediaView`) suitable for result/pass screens with `wrap_content` height.
  - `IAds.NativeAdSize.Medium` caps `MediaView` height at `min(120 dp, 16% screen height)`.
