# ADR 007 - Phase 1 uses AGP 8.13, not AGP 9

Status: accepted, 2026-11-24. Supersedes the build-tool part of ADR 001.

## Context
ADR 001 picked AGP 9.2. While preparing Phase 1 the public Dagger issue tracker showed
that Hilt's Gradle plugin was not compatible with AGP 9 in release 2.58, and that 2.59 added
AGP 9 support but shipped with a missing runtime annotation that broke builds until fixed.
This sandbox cannot resolve Maven artifacts, so a newer Hilt release that fixes this could
not be confirmed here. A skeleton that depends on an unconfirmed Hilt + AGP 9 pairing would
likely fail on the first sync.

## Decision
- Phase 1 pins AGP 8.13.0, Gradle 8.13, Kotlin 2.2.20, KSP 2.2.20-2.0.3, Hilt 2.58.
  Hilt 2.58 is the version the Dagger maintainers' own AGP 8 pin points at.
- The Kotlin Android plugin is applied explicitly (AGP 8 behavior).
- compileSdk and targetSdk stay 36, minSdk stays 26 (ADR 001 still holds for those).

## Consequences
- All other versions in gradle/libs.versions.toml come from the late-2025 stable set and
  were not resolved here. Sync in Android Studio and bump anything it flags.
- Migrating to AGP 9 becomes its own small task once a Hilt release with working AGP 9
  support is confirmed. Follow the AGP upgrade assistant, drop the explicit Kotlin plugin
  (built-in Kotlin), and re-run the full test suite. Track it in PROGRESS.md.
