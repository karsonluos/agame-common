# Map provider keys

The `amapmap`, `amaplocation`, `mapboxmap`, and `googlemap` AARs do not contain provider keys.
The consuming Android application must supply keys for the providers it integrates:

```kotlin
// app/build.gradle.kts
android {
    buildFeatures {
        resValues = true // Required on AGP 9+ when using resValue(...)
    }

    defaultConfig {
        manifestPlaceholders["AMAP_API_KEY"] =
            providers.gradleProperty("AMAP_API_KEY").get()

        manifestPlaceholders["GOOGLE_MAPS_API_KEY"] =
            providers.gradleProperty("GOOGLE_MAPS_API_KEY").get()

        resValue(
            "string",
            "mapbox_access_token",
            providers.gradleProperty("MAPBOX_ACCESS_TOKEN").get(),
        )
    }
}
```

For `:googlemap` (requires `minSdk >= 24` per `play-services-maps:20.1.0`), add the Google Maps SDK meta-data entry to your app's `AndroidManifest.xml`:

```xml
<meta-data
    android:name="com.google.android.geo.API_KEY"
    android:value="${GOOGLE_MAPS_API_KEY}" />
```

Store the values outside version control, for example in the consuming project's
`~/.gradle/gradle.properties` or CI secrets:

```properties
AMAP_API_KEY=your-amap-key
GOOGLE_MAPS_API_KEY=your-google-maps-key
MAPBOX_ACCESS_TOKEN=your-mapbox-public-token
```

## Coordinate datum & multi-engine switching

- All public `:imap` coordinates, markers, routes, polygons, and callbacks are **WGS-84**.
- Datum projection is determined automatically by the active map type:
  - `:mapboxmap` built-in styles → `WGS84`
  - `:mapboxmap` external styles (`MapStyleSpec.CustomUri`) → declared on `CustomUri.coordinateSystem` (defaults to `WGS84`)
  - `:googlemap` (`id = "google"`) → `GCJ02` (identity no-op outside mainland China)
  - `:amapmap` (`id = "amap"`) → `GCJ02` (identity no-op outside mainland China)
- Apps integrating multiple map engines simultaneously can pass `adapterId` (`"mapbox"`, `"google"`, `"amap"`) directly to `MapRuntime.initialize(...)`, `rememberAppMapController(...)`, and `AppMap(...)` without mutating global selection.

If a provider is not used, do not include that provider's AAR. A missing AMap
placeholder fails the consuming app's manifest merge. The Mapbox AAR contains an
empty default resource so it can be published independently; the consuming app's
`resValue` overrides that resource with its own token.

`MAPBOX_DOWNLOADS_TOKEN` is separate from `MAPBOX_ACCESS_TOKEN`: it authorizes Gradle
to download Mapbox SDK artifacts and must be configured in the consuming project's
Mapbox Maven repository credentials or CI environment.

## AMap privacy consent

Neither `amapmap` nor `amaplocation` fabricates AMap privacy agreement internally.
After showing your app's privacy policy and receiving explicit user consent, report
consent before initializing AMap map or starting AMap location:

```kotlin
MapRuntime.updatePrivacyConsent(context, privacyShown = true, privacyAgreed = true)
MapRuntime.initialize(context)

LocationModule.updatePrivacyConsent(context, privacyShown = true, privacyAgreed = true)
```

## Runtime policies

- **Location diagnostics trace log**: disabled by default so production builds do not
  write raw coordinates to Logcat or disk. Enable explicitly when diagnosing:
  ```kotlin
  LocationModule.configure(enableTraceLog = true, enableLastLocationCache = true)
  ```
- **Mapbox telemetry**: disabled by default inside `MapRuntime.initialize(context)`.
  Set `MapboxConfig.disableTelemetry = false` beforehand to keep Mapbox defaults.
- **Provider attribution placement**: pass `attributionPlacement = MapAttributionPlacement(...)` to `AppMap(...)` when bottom overlays would otherwise cover the Mapbox logo / ⓘ button (or AMap logo). Google Maps ignores this parameter so camera focus is never shifted.
- **Polygon layering & batching**: set `MapPolygon(placement = MapPolygonPlacement.BELOW_LABELS)` for fog/region overlays that should sit above roads and below base-map labels (Mapbox Standard `middle` slot or below the first symbol layer). Same-style polygons on `:mapboxmap` are automatically batched into a single `MultiPolygon` source/layer.
