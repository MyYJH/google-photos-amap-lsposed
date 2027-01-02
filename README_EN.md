<p align="center">
  <img src="docs/assets/hero-banner.png" alt="Photos Location Map — location map module for Google Photos" width="100%">
</p>

# Photos Location Map

**Chinese name: Google 相册位置地图模块** · An LSPosed / Vector location map module for the latest Google Photos

[简体中文](README.md) | **English**

> [!IMPORTANT]
> **Version support: this project targets only the latest version of Google Photos.** Every new module release will state the Google Photos version it was built for in its release notes.
>
> **Current version v1.3.0 is adapted to:** Google Photos **8.4.0.1038368332** (versionCode `52841751`).

> The cover image and the mode preview below are illustrations made from real AMap tiles, not phone screenshots. The circular markers in the artwork are decorative.

If you encounter any problems while using this module, please submit them to [Issues](https://github.com/MyYJH/Google_Photos-amap/issues).

## Overview

This is an experimental **LSPosed / Vector module**. It overlays AMap tiles on Google Photos' map screens and redraws the photo pins supplied by Photos, so the areas that fail to load with Google's map can be shown on an AMap map.

- It does not modify the Google Photos APK, your account, photos, or backups.
- It does not replace Google Play services; it only uses hooks to read the map camera, markers, and map-type state from the original map objects.
- It needs no AMap Open Platform API key.
- It supports only the **latest version of Google Photos**. The currently verified version is **8.4.0.1038368332**.

> [!NOTE]
> This module replaces **map rendering**, not the whole Google Maps SDK with the AMap Android SDK. Google Photos' internal `GoogleMap` / `Marker` objects are an obfuscated private implementation; dropping in AMap's SDK would break many internal APIs. The current approach keeps the original map's camera, gestures, and Photos data callbacks, and replaces only what is actually drawn: the map and photo pins. It is a practical compromise that works.

## Features

### Places map page

- An AMap 2x high-resolution road map, with a transparent AMap label layer on top showing cities, districts, road names, and POIs.
- Redraws the photo markers from Photos: ordinary points, the selected photo's thumbnail marker, and the app's photo-cluster behavior remain visible.
- Converts coordinates from the WGS-84 used by Photos to GCJ-02 for AMap, keeping photo pins aligned with AMap's China map data.
- Keeps the original gestures: pan, pinch zoom, rotation, and so on. The map follows the original camera's target, zoom, and bearing.
- Automatically follows the default / satellite / terrain switch under **⋯ → Map layers** in Photos.

### Three map modes

![Three map modes: Default, Satellite, and Terrain](docs/assets/modes.jpg)

| Mode | Implementation |
| --- | --- |
| **Default** | AMap 2x high-resolution road tiles (without labels) + AMap 1x transparent road/label layer |
| **Satellite** | AMap satellite imagery + AMap transparent road/label layer |
| **Terrain** | AMap road map + Esri `World_Shaded_Relief` hillshade (50% opacity) + AMap label layer |

AMap's public raster tiles do not include a separate terrain source, so Terrain mode creates the look by layering Esri's global hillshade over AMap's map. In Terrain mode the lower-left corner shows `高德地图 · 地形阴影 © Esri` (AMap · terrain shadow © Esri). If `server.arcgisonline.com` is unreachable, the module falls back to the ordinary AMap road map; basic usage is unaffected.

### Other details

- **No API key**: requests go directly to AMap's tile services; no AMap Open Platform console project is needed.
- **Map data savings**: once the module takes over a map, it switches the underlying GoogleMap to `MAP_TYPE_NONE`, so Google stops loading map tiles. The camera, gestures, photo markers, and Google Photos' own data requests continue to work.
- **Ready after restart**: install, enable the module for the right scope, force-stop Photos, and reopen it. There is no need to clear Photos' data.
- **No writes to Photos data**: the module only reads map state and draws an overlay on top of the view.

## Installation

**Requirements**

- A LSPosed / Vector framework that supports **libxposed API 102**. Verified on **Vector v2.2**.
- **Fixed scope**: the module declares only `com.google.android.apps.photos` in `META-INF/xposed/scope.list` and sets `staticScope=true`; LSPosed / Vector Manager fixes its scope to Google Photos.
- Currently adapted only to **Google Photos 8.4.0.1038368332** (versionCode `52841751`).
- An Android 17 / API 37 device is recommended; other Android versions have not been tested.

**Steps**

1. Download and install the latest APK from [Releases](https://github.com/MyYJH/Google_Photos-amap/releases/latest).
2. Open **LSPosed / Vector Manager → Modules** and enable **Google 相册位置地图** (the app's launcher name).
3. No need to pick a scope: the module's `staticScope` is already fixed to **Google Photos** (`com.google.android.apps.photos`).
4. **Force stop** Google Photos in the system app info, then reopen it.
5. Go to **Collections → Places → Your map**. After the map loads, it should show the AMap map.
6. In photo details, the location card for a geotagged photo should also show an AMap map.

> Users who already installed an earlier version of this module can update by installing a newer release over the old one; official Releases are signed with the same test key. A source build without the signing key configured generates an ephemeral key and may require uninstalling the previous version before installation.

## Troubleshooting

First check that the module was injected into the Photos process:

```powershell
adb logcat -d -s PhotosAMap:I | Select-Object -Last 120
```

On the Places map page you should normally see lines such as:

```text
PhotosAMap: loaded Google Photos process; targetVersionCode=52841751
PhotosAMap: hooks installed
PhotosAMap: GoogleMap wrapper created -> state@...
PhotosAMap: AMap overlay attached: ...
```

On the photo details page you should also see:

```text
PhotosAMap: photo-detail MapView hook installed
PhotosAMap: GoogleMap wrapper created -> state@...
PhotosAMap: first marker captured; state@...
PhotosAMap: photo-detail AMap overlay attached: ...
```

Common cases:

- **No `hooks installed`**: the module is not enabled, Photos is not selected in its scope, or Photos was not force-stopped after enabling.
- **`hooks installed` appears, but no `GoogleMap wrapper created`**: the screen you opened has not created a map object, or this Photos version is not the adapted version.
- **The Places map works, but photo details look unchanged**: make sure you are on v1.3.0 or newer and look for `photo-detail MapView hook installed`.
- **The light map appears with missing tiles**: tiles are downloaded one by one on first use; wait a few seconds and confirm the device can reach `*.is.autonavi.com`.
- **Terrain mode has no hillshade**: check whether the device can reach `server.arcgisonline.com`; without it, Terrain mode falls back to the ordinary AMap road map.
- **The module does not load at all**: check the Vector log for `Failed to load class ...HookEntry`. If it appears, enable LSPosed/Vector logging and attach the exception stack trace.

## How it works

The module installs its hooks for the exact adapted Google Photos version. The obfuscated class names and call flow for the current version are as follows (shown only to explain the implementation):

The module uses modern **libxposed API 102**. `META-INF/xposed/module.prop` sets `staticScope=true`, and `META-INF/xposed/scope.list` contains only Google Photos, so its scope in LSPosed / Vector Manager is fixed and cannot be pointed at other apps.

```text
MapExploreActivity
 └─ MapExploreFragment (Laoag)
     ├─ SupportMapFragment → map-ready callback → byag (obfuscated GoogleMap wrapper)
     ├─ byag.a()  → CameraPosition
     ├─ byag.b(bybh) → bybg (add Marker)
     ├─ bybg.f(LatLng) → update Marker position
     ├─ bybg.j(bxbj) → update Marker icon
     ├─ bybg.d() → remove Marker
     └─ byag.c() → clear map
```

Photo details page:

```text
LocalPhotosActivity (photo viewer)
 └─ details RecyclerView
     ├─ com.google.android.gms.maps.MapView (photos_mediadetails_location_map_view)
     │   └─ com.google.maps.api.android.lib6.lite.m (Maps Lite Mode renderer)
     └─ location card, "Open in Maps"

MapView.a(byam) → wrap the byam callback → capture byag
→ bind the matching MapState to that MapView → add the AMap overlay canvas
```

`MapOverlay` draws a transparent overlay above Google's renderer, reads the camera from `byag.a()`, converts coordinates locally, and requests AMap tiles. It does not consume touch events; they continue to the original Google map. The app's own photo grid, marker-click, and data-loading logic therefore keep working.

So that Google does not keep downloading its map underneath the AMap canvas, the module rewrites `byag.e(...)` (set map type) to `0` (`GoogleMap.MAP_TYPE_NONE`). For a MapView that never calls `e(int)` itself (the photo-details map, for example), it applies `MAP_TYPE_NONE` once the camera is ready. The camera, gestures, markers, and camera callbacks remain handled by the original `GoogleMap` object.

Main source files:

| File | Purpose |
| --- | --- |
| `HookEntry.java` | Xposed entry point; finds obfuscated classes, installs hooks, binds MapViews |
| `MapOverlay.java` | Downloads, caches, and draws AMap tiles, labels, and terrain shading; draws photo pins |
| `MapRegistry.java` | Stores camera, marker, and MapView binding state keyed by `byag` / `bybg` objects |
| `Geo.java` | WGS-84 → GCJ-02 coordinate conversion |
| `IconUtil.java` | Captures the original marker icons |
| `SettingsActivity.java` | In-app installation notes page |

## Known limitations

- **Only the latest Google Photos is supported**: currently only the obfuscated names and layout of **8.4.0.1038368332** are adapted. After a Photos update, a new module release may be needed.
- **This is a map overlay, not a full AMap Android SDK replacement.** The original map control still handles the camera, gestures, and Photos data callbacks underneath.
- The data-saving optimization stops Google map tile loading only. Google Photos' own requests for photos, markers, and account data still use the network, so this is not a fully offline mode.
- Photo-marker taps are still hit-tested by the underlying Google map. After GCJ-02 correction, a tap may land slightly away from the visual pin; selecting the photo from the list is a reliable alternative.
- AMap tiles are used up to zoom level 18; zooming in further upscales level-18 tiles, which may look soft.
- Default-mode labels come from AMap's 1x transparent road tiles (its 2x tiles have no text). They are upscaled on the canvas, so they are readable but less sharp than native 2x text.
- Terrain shading comes from Esri, not AMap's own terrain data, and requires access to `server.arcgisonline.com`.
- Route planning and place search are outside the scope of this module.
- AMap's standard road map has limited overseas coverage, including Hong Kong, Macau, and Taiwan.
- Verified only on Android 17; other Android versions have not been tested.
- This project is not affiliated with Google, AMap, or Esri and is not an official product of any of them.

## Building from source

GitHub Actions runs [`scripts/build-apk.sh`](scripts/build-apk.sh) automatically and uploads the APK as an artifact.

```bash
# Requires JDK 17 + Android SDK (build-tools with aapt2, d8, zipalign, apksigner)
bash scripts/build-apk.sh
# Output: dist/photos-amap-lsposed-v1.3.0.apk
```

The build uses only Android SDK tools, the JDK, and the bundled `libs/libxposed-api-102.jar`; it does not use Gradle to download plugins.

**Signing:** official Releases are signed with a fixed project signing key that is not stored in the repository. GitHub Actions decodes it from the repository secret `SIGNING_KEYSTORE_BASE64` during the build. When that secret is not configured (for example in a fork or local build), the build script generates an ephemeral key. The resulting APK is installable, but its signature differs from official Releases.

## Network requests and notices

- AMap map, label, and satellite tiles are requested from `*.is.autonavi.com` and `*.autonavi.com`; Terrain mode also requests `server.arcgisonline.com`. These requests reveal the approximate map area currently being viewed.
- Photos, account data, and backups continue to be handled by Google Photos. This module does not collect, upload, or store that data.
- This module is not an official Google or AMap product. Google, Google Photos, AMap, and Esri names and trademarks belong to their respective owners.
- When using AMap tiles, Esri services, and this project, you are responsible for complying with the relevant terms of service and local laws.

## Acknowledgements

- [GCJFIX](https://github.com/chnzzy/GCJFIX): its approach to aligning Google Photos WGS-84 photo coordinates with mainland-China map coordinates was a useful reference.
- [reseam-photos-patches](https://github.com/onec526/reseam-photos-patches): its Google Photos maps-compatibility work helped clarify the overlay approach.
- Thanks to the authors and contributors of LSPosed, Vector, Android, and the map-data services used here.

## Tested device

- **Tested model:** Google Pixel 10 Pro
- **Android build number:** `CP4A.261105.040.A1`
