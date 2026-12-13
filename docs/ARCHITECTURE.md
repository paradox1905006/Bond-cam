# Architecture

Layers inside :app: ui (Compose and ViewModels, unidirectional state) -> domain (use cases, repository
interfaces) -> data and feature packages (runtime, storage, telegram, backup, rtsp) -> core modules.

## Runtime
RecordingService (foreground, specialUse) starts BondCamRuntime, which owns every long-running loop:
- RecordingCoordinator: one supervised loop per enabled camera (ffmpeg stream copy, reconnect, finalize)
- SegmentFinalizer: closed .ts to verified faststart MP4, Room row, queued upload job
- TransferManager: persistent upload and backup queue, idempotent, gated by network, power and safety
- HealthMonitor: samples battery, thermal, storage and queue; SafetyPolicy decides throttle or pause
- HeartbeatManager: status message (recorder) or dead-man check (viewer)
- DbBackupManager: daily export and restore, started from an hourly check in the runtime

## Telegram
One TelegramGateway interface. RateLimitedGateway wraps either TdlibGateway (JSON through reflection) or
UnavailableGateway, and is the only Telegram path. TopicResolver maps recordings to forum topics and keeps primary
and backup topic ids separate.

## Rules enforced in code
- Room is the source of truth; no destructive migration fallback.
- Time and dispatchers are injected for deterministic tests.
- Secrets only through SecretStore; settings DataStore never holds secrets.
- Logs only through the redacting tree; captions and exports never contain credentials.
- Local files are deleted only when verified in both groups, not kept and not in use.
- Every capability that does not exist says so in the UI instead of pretending.
