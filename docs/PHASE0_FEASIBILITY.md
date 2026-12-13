# BondCam - Phase 0 Feasibility Report

Date: 2026-11-24. Scope: decisions only, no feature code.

## 1. Verdict

BondCam as specified is buildable as a native Android app. Three parts of the spec
need honest limits, and the app must say so in the UI:

1. Remote live viewing without any server is not possible (no NAT traversal).
   Remote alternatives are "latest segment" and "remote snapshot" (spec section 39).
2. Engine B (camera-pull) only works for cameras whose adapter declares a real
   recording/download interface. Everything else is "not supported", never faked.
3. Dead-man alerts need a second (viewer) device or a person reading the status
   message. A bot cannot run code by itself without hosting.

## 2. Decisions

| Topic | Decision | ADR |
|---|---|---|
| minSdk | 26 (Android 8.0) | 001 |
| compileSdk / targetSdk | 36 / 36 (re-check Play target rules before release) | 001 |
| Build | Phase 1: AGP 8.13, Gradle 8.13, JDK 17, Kotlin 2.2.20 (AGP 9 later, see ADR 007) | 001, 007 |
| TDLib | Build from the official tdlib/td source with NDK r28+ (16 KB aligned); pin one commit | 002 |
| FFmpeg | LGPL-only, behind a MediaToolkit interface; self-built is the release target | 003 |
| Foreground service | Single service, type specialUse (no 6-hour timeout) | 004 |
| Modules | Start small: :app plus 7 core modules; features as packages first | 005 |
| Google services | None. No GMS, Firebase or ML Kit. Works on microG / de-Googled devices | 006 |
| Distribution | F-Droid / GitHub first. Play Store is a stretch goal with known policy risk | 006 |

## 3. Phase 1 module list

:app, :core:common, :core:model, :core:database, :core:datastore, :core:security,
:core:designsystem, :core:testing.

Later splits, only when a boundary earns it: :telegram:client, :video:recorder,
:video:playback, :feature:* modules.

## 4. Known risks

### Telegram
- Automating a user account can conflict with Telegram's terms and trigger anti-spam
  limits. Use a dedicated account, show a risk acknowledgement before setup.
- Telegram is not an officially supported CCTV backend and storage is not guaranteed.
  The backup group protects against deleted messages, not against losing the account.
  Add a second trusted admin to both groups.
- FloodWait must be honored globally by one gateway. Never retry per screen.
- Upload limit differs by account (premium or not). Read it from TDLib at runtime.
- The Bot API cannot be used for video transfer (small file limits). Bot is for topics,
  alerts and small JSON only.
- Server-side copy: the bot's copyMessage and the user client's forwardMessages with
  send_copy are the candidates for the real-time backup copy. Both must be tested against
  large videos in Phase 5 before the design relies on them. Fallback is re-upload.
- Progressive playback relies on TDLib partial downloads and a faststart/fragmented MP4.
  Nothing undocumented (no CDN tricks).

### Android
- Android 14+ requires a foreground service type. Android 15 puts a 6-hour-per-24-hours
  timeout on dataSync and mediaProcessing, which would kill a 24/7 recorder (ADR 004).
- OEM battery killers (Xiaomi, Realme, Oppo, Vivo, Samsung) will still kill the service.
  Setup guide must cover per-OEM settings. Reboot recovery must be tested on a real phone.
- An .mp4 killed mid-write loses its index. Record to a crash-safe container
  (fragmented MP4 or MPEG-TS), then remux to faststart MP4 after the segment closes.
- Executables cannot be run from app data on modern Android. FFmpeg must be loaded as a
  native library (JNI) or executed from the native library directory.
- SD card access goes through SAF or app-specific external storage. Removal during
  recording must stop safely and raise a critical event.
- 16 KB page size: every .so (TDLib, FFmpeg, anything else) must be verified with
  llvm-readelf, in CI, on every build.

### Play Store
- specialUse foreground services need a Play Console declaration and justification.
- Battery-optimization exemption requests are restricted on Play.
- A Telegram user-account client uploading automatically may draw review attention.
- Audio recording and surveillance apps get extra scrutiny: audio off by default,
  first-run legal notice, no hidden icon or disguised notification (spec section 42).

### Build
- AGP 9 changes the DSL and bundles Kotlin. Hilt, KSP and Room versions must be chosen
  to match AGP 9.2 / KGP 2.2.10+ in Phase 1. This sandbox could not resolve or build
  them, so the first real validation is ./gradlew assembleDebug in Android Studio.
  If a plugin is not AGP 9 compatible, the documented fallback is the newest AGP 8.x
  with android.newDsl handling per the AGP upgrade notes.

## 5. Not done in Phase 0

- No exact TDLib commit or FFmpeg tag is pinned yet (ADR 002, 003 say when).
- Nothing was compiled. Phase 1 will be the first compiling project, validated in
  Android Studio.
