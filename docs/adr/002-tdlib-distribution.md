# ADR 002 - TDLib distribution

Status: accepted, 2026-11-24. Exact commit pinned in Phase 4.

## Decision
Build TDLib from the official tdlib/td repository (its example/android build scripts)
with NDK r28 or newer, pin a single upstream commit, and consume the resulting AAR/.so
files through one Gradle module boundary (:telegram:client later).

## Reasons
- BondCam stores a Telegram session for the user's account. Running an unofficial prebuilt
  binary there is a supply-chain risk we can avoid.
- Several third-party prebuilt TDLib Android AARs exist and some advertise 16 KB
  alignment. They are useful for early development only, never for a release.
- License is Boost Software License 1.0, compatible with FOSS distribution.
- Source builds fit F-Droid's build-from-source expectation.

## Rules
- Every .so must pass llvm-readelf LOAD alignment 0x4000 check in CI.
- api_id and api_hash are entered by the user in the app. Never bundled.
- TDLib database encryption key is generated in the Android Keystore.
- All calls go through one rate-limited gateway interface (FakeTelegramGateway for tests).

## Open item
Pin the exact commit and record its checksum when Phase 4 starts.
