# Family Map

An open-source, private alternative to Life360 for Android. See your family on a live
map, get notified when someone arrives at or leaves a place, look back at location
history, check in, and send an SOS — with everything **end-to-end encrypted** between
your family's phones.

## Install

On your Android phone, download **[FamilyMap.apk](https://github.com/longrangelab/360-alternative/raw/main/downloads/FamilyMap.apk)**, open it and allow the install. (This build talks to the maintainer's own Firebase server; to run your own, see *Set up your own server* below.)

## Features

| Life360 feature | Family Map |
|---|---|
| Live family map | ✅ OpenStreetMap, member pins with accuracy circles, tap to focus |
| Background location sharing | ✅ Foreground service, adaptive GPS (still / moving / driving) |
| Pause / bubble sharing | ✅ One-tap pause on the map or notification; family sees "paused", never your location |
| Places & arrival/departure alerts | ✅ Shared places with adjustable radius; alerts to every phone |
| Location history | ✅ Per-member daily route on the map (2–90 days, default 30) |
| Battery level & low-battery alert | ✅ Shown on each member; alert at 15% |
| Check-in | ✅ "I'm here and OK" with optional message and place |
| SOS / help alert | ✅ Hold-to-send; full-screen alarm on family phones with Call and Directions |
| Driving detection & drive reports | ✅ Automatic trips: distance, top speed, hard braking, rapid acceleration, time over your speed limit |
| Crash detection | ✅ While driving: impact + stop → "Are you OK?" countdown → automatic SOS |
| Circle chat | ✅ Family messages + activity feed |
| Status ("At Home since 3:12 PM", "Driving · 42 mph") | ✅ |
| Ads, data selling, tracking | ❌ None |

## Privacy

* A random 256-bit **family key** is created on the first phone and copied to other phones only
  by scanning a QR code. It is never uploaded and Android backup is disabled for the app.
* Every location, place, message, history batch and profile is sealed with **AES-256-GCM** (key
  derived with HKDF-SHA256) before upload. The server path is bound into the authenticated data,
  so data can't be moved or altered without detection.
* The server (your own free Firebase Realtime Database) only stores ciphertext under an
  unguessable family id. It can see *when* phones write, but not *where* anyone is.
* History is kept on the phones; encrypted copies on the server are deleted after the
  history period. Leaving the family deletes your uploads and wipes local history.
* Map tiles come from OpenStreetMap, which sees which map area is being viewed (like any web map).
* No analytics, ads or third-party SDKs besides Firebase (transport) and Google Play location services.

## Set up your own server (5 minutes, free)

1. Create a project at <https://console.firebase.google.com> (Spark plan, no billing needed).
2. **Security → Authentication** → enable the **Anonymous** provider.
3. **Databases & Storage → Realtime Database** → create a database, then paste
   [`firebase-rules.json`](firebase-rules.json) into the **Rules** tab and publish.
4. **Project settings → Your apps → Android** → register any package name and download
   `google-services.json` into `app/` (it is git-ignored).

## Build

```sh
./gradlew :app:assembleRelease   # needs Android SDK 35 and JDK 17+
```

Release signing reads `keystore.properties` (git-ignored) or the `FM_KEYSTORE_*` environment
variables. Without them the release APK is unsigned.

## How it works

```
Phone A ── seal(AES-GCM, family key) ──► Firebase RTDB /families/<id>/… ──► Phone B ── open()
```

* `crypto/FamilyKey.kt` — key, HKDF, encryption
* `net/Relay.kt` — Firebase reads/writes (ciphertext only)
* `service/TrackerService.kt` — location, places, drive & crash detection, battery
* `data/Repo.kt` — app state; `ui/` — Jetpack Compose screens

## License

MIT
