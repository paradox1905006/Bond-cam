# ADR 006 - No Google Play Services, and distribution

Status: accepted, 2026-11-24

## Decision
- No Google Play Services, Firebase, ML Kit or Play Integrity dependency anywhere.
- Material You dynamic color is used (framework API on Android 12+), with a BondCam
  fallback scheme (blue on pitch black) for older devices and AMOLED mode.
- Primary distribution: F-Droid and GitHub releases. Play Store is optional and carries
  the policy risks listed in the feasibility report.
- Package name proposal: com.dparadox.bondcam. Easy to change before Phase 1 files exist.
- No analytics or crash reporting by default.

## Consequences
- Works on microG and fully de-Googled phones, which are likely recorder devices.
- Notifications and push are local only. Remote alerts travel through Telegram messages.
- Dependencies must be FOSS-licensed so F-Droid inclusion stays possible.
