# Security notes

- Secrets (camera passwords, Telegram api_id/api_hash, TDLib database key, app lock PIN hash) are stored only
  as AES-256-GCM blobs wrapped by an Android Keystore key, bound to their own name. They are never logged,
  exported, or placed in a backup. `allowBackup` is off.
- Logs go to logcat only through a redacting tree that strips URL credentials, bot-token shapes, key=value
  secrets and api_hash-shaped strings. Release builds log warnings and above.
- Captions and database exports never contain credentials, stream URLs or local paths.
  Exports contain camera names, hosts and usernames but not passwords.
- Network: cleartext HTTP is off and user-installed certificate authorities are not trusted.
  Cameras are reached over plain RTSP on the local network, which is how most IP cameras work; keep them off the
  public internet.
- App lock: PIN stored with PBKDF2-HMAC-SHA256 (120,000 iterations), increasing delay after wrong tries,
  optional biometric unlock, lock on cold start and after a timeout. Screenshots and recents thumbnails are
  blocked by default (FLAG_SECURE).
- Not implemented: client-side encryption of uploaded recordings (the spec's optional encrypted-upload mode).
  Anyone with access to the Telegram groups can watch the videos. Treat group membership as camera access.
- No analytics, crash reporting, advertising or Google services.
- Privacy and legality: you are responsible for consent and signage where you record, and for audio laws.
  Audio is off by default. The first-run notice states this. There is no hidden icon or disguised notification.
