# ADR 001 - SDK levels and toolchain

Status: accepted, 2026-11-24. Build-tool versions superseded by ADR 007 (AGP 8.13 for Phase 1). SDK levels unchanged.

## Decision
- minSdk 26, compileSdk 36, targetSdk 36.
- AGP 9.2.x, Gradle 9.4.1, JDK 17, Android Build Tools 36.0.0, NDK 28.2.x (AGP 9 default).
- Kotlin via AGP built-in Kotlin (KGP 2.2.10 or newer). Do not apply
  org.jetbrains.kotlin.android.

## Reasons
- minSdk 26: notification channels are guaranteed, the common TDLib prebuilt AARs list
  API 26 as their floor, and old phones that people repurpose as recorders are mostly
  Android 8 or newer. Cost: Android 7 phones are excluded.
- targetSdk 36: foreground-service-type rules (14+) and 16 KB page rules (15+) apply, and
  we want to design for them from day one rather than retrofit.
- compileSdk 36 rather than 37: AGP 9.2 supports up to 37, but staying one below keeps
  library compatibility simple. Raise it when a dependency requires it.

## Consequences
- Phase 1 must confirm Hilt, KSP, Room and Compose compiler versions that work with
  AGP 9 built-in Kotlin. Record the result in the version catalog comments.
- Before any release, re-check Google Play's current target API requirement.
