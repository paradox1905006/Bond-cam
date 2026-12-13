# ADR 004 - Foreground service type for 24/7 recording

Status: accepted, 2026-11-24. Re-verify at Phase 3 against the current Android docs.

## Decision
One foreground service, type specialUse, with a manifest property describing the use
("network camera recording and upload"). WorkManager handles short deferrable jobs only
(database export, reconciliation, retention).

## Why not the others
- dataSync and mediaProcessing: since Android 15 these get a timeout of about 6 hours per
  24 hours. A recorder that must run continuously would be stopped.
- camera and microphone: BondCam does not use the phone's own camera or mic. Audio, if
  enabled, comes from the RTSP stream.
- connectedDevice: intended for Bluetooth, USB and similar hardware, not an IP camera.

## Consequences
- Google Play needs a specialUse declaration. F-Droid does not.
- The service persists engine state, restarts after reboot (BOOT_COMPLETED) and shows a
  persistent, honest notification (no disguised notification text).
- Handle onTimeout anyway and fail safe if a platform change adds limits.
