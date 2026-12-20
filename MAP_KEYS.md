# Map provider keys

## Playback and grid coordinates in v2.29.0

`:sportui` uses `:trajectory` internally for UTM and MGRS display and playback indexing. No map key changes are required. When calling `RouteGeometry` directly, add `:trajectory` to the app. Supply timestamps in milliseconds, identify segment starts, and use seconds for seeks. Keep the app's distance calculation and gap rules in the callback to `cumulativeDistances`.

## Route thumbnail cache in v2.28.0

Create one `com.robining.games.map.RouteThumbnailCache("route_thumbnails", version = 1)` per app-private directory. Call `file(context, id)` to look up a PNG and `save(context, id, bitmap)` to encode it asynchronously. Keep the bitmap valid until the writer callback. Dispatch UI work to the main thread. Use `remove` or `removeAll` when deleting routes. Version changes invalidate lookups, so regenerate missing thumbnails from the original recording.

As of `v2.3.0`, `sportcore` validates coordinate ranges and coordinates altitude requests without a map SDK.
The host still supplies the map adapter, credentials and coordinate conversion. Move quota and marker writes
to `onAltitudeResolved` as described in [the upgrade guide](MIGRATION.md).

The optional v2.5.0 `frame.queryElevationMeters` sends WGS84 coordinates to OpenTopoData and can fall back to Open-Meteo. Check consent and disclosure before invoking it. See [usage](USAGE.md).

The `amapmap`, `amaplocation`, `mapboxmap`, `openfreemap`, `osmmap`, and `googlemap` AARs do not contain provider keys.
Because `:openfreemap` and `:osmmap` currently render through `:mapboxmap`, hosts integrating either module must also configure `MAPBOX_DOWNLOADS_TOKEN` and `mapbox_access_token`.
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
  - `:mapboxmap` (`id = "mapbox"`) built-in styles → `WGS84`
  - `:mapboxmap` external styles (`MapStyleSpec.CustomUri`) → declared on `CustomUri.coordinateSystem` (defaults to `WGS84`)
  - `:openfreemap` (`id = "openfreemap"`) → `WGS84` (keyless OpenFreeMap vector styles rendered via `:mapboxmap`)
  - `:osmmap` (`id = "osm"`) → `WGS84` (offline-first XYZ raster proxy via `:imap` `OfflineMapRuntime`, rendered via `:mapboxmap`; Thunderforest keys are injected by the host via `OsmTileSources.registerThunderforest(apiKey)`)
  - `:googlemap` (`id = "google"`) → `GCJ02` (identity no-op outside mainland China)
  - `:amapmap` (`id = "amap"`) → `GCJ02` (identity no-op outside mainland China)
- Apps integrating multiple map engines simultaneously can pass `adapterId` (`"mapbox"`, `"openfreemap"`, `"osm"`, `"google"`, `"amap"`) directly to `MapRuntime.initialize(...)`, `rememberAppMapController(...)`, and `AppMap(...)` without mutating global selection.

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
- **Loopback tile proxy cleartext traffic**: `:imap`'s `MapTileServer` binds to `127.0.0.1`. On Android 9+, hosts using `:osmmap` or `OfflineMapRuntime` must permit cleartext traffic to loopback in `network_security_config.xml` (for example `<domain-config cleartextTrafficPermitted="true"><domain includeSubdomains="false">127.0.0.1</domain></domain-config>`).
