# BondCam - PROGRESS

Last updated: 2026-11-24

IMPORTANT: nothing here has been compiled or run. The authoring environment had no Android SDK, no Gradle
and no network. Treat the whole project as "written, not yet built". The first build in Android Studio is the
real test; expect a few compile errors to fix. See README.md and docs/BUILD_AND_SETUP.md.

## Phases (all written)
- [x] Phase 0 feasibility report and ADRs 001 to 008
- [x] Phase 1 skeleton: modules, Room, DataStore, security core, themes, navigation, legal notice
- [x] Phase 2 cameras: CRUD, encrypted passwords, RTSP test, live preview
- [x] Phase 3 recording: ffmpeg process toolkit, Engine A coordinator, finalizer, storage manager
- [x] Phase 4 Telegram: reflective TDLib gateway, login, groups, topic resolver, session
- [x] Phase 5 backup: persistent queue, idempotent upload, server-side copy, verification
- [x] Phase 6 viewing: gallery, player, downloads, MediaStore save and share
- [x] Phase 7 database export and restore from manifest
- [x] Phase 8 health monitor, safety policy, events, hybrid contract (no Engine B adapters)
- [x] Phase 9 viewer role, heartbeat, dead-man alert, capacity planner, app lock
- [~] Phase 10 hardening: docs, signing configuration, ProGuard rules done. Not done: lint baseline, ktlint,
      detekt, Compose UI tests, CI, device testing

## Tests written
JVM: Redactor, AesGcmCipher, PinHasher, SettingsDataStore, SegmentNaming, TopicNaming, CaptionBuilder,
CapacityPlanner, SafetyPolicy and EnginePolicy, CleanupPolicy, Backoff, RtspProtocol (RFC 2617 digest vector),
RateLimitedGateway (virtual time), EventsViewModel.
Instrumented: EventDao in-memory Room.
Not covered: TransferManager, RecordingCoordinator, DbBackupManager, TdlibGateway, Compose UI.

## Needs verification on a real setup
1. Gradle sync and build (versions in gradle/libs.versions.toml were not resolved here)
2. ffmpeg binary runs from the native library directory and records a real RTSP camera
3. TDLib JSON gateway against a live account (checklist in docs/TELEGRAM_RISKS.md)
4. 16 KB alignment of both native binaries
5. Reboot recovery and OEM battery behaviour on the actual recorder phone

## Status vocabulary
implemented / partially implemented / not supported (docs/FEATURE_STATUS.md)


## 2026-11-26 second round
Bot backup (BotApi, BotBackup, TopicResolver mirroring, TransferManager/DbBackupManager bot paths), separate DB backup/restore with source and range, Backup screen, Bangla strings, TDLib start lock and session-loss reporting. See CHANGELOG.

## v10
- RTSPS camera support (Secure switch, paste-address field, TLS test), database schema 2, TLS-capable FFmpegKit artifact.
- README rewritten: how the app works, every feature, camera and Telegram setup, bot backup, restore, settings map, limits.
- Not compiled or run in the authoring environment; RTSPS tested only against a local self-signed TLS server.
