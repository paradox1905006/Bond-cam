# Telegram risks and first-run verification

## Risks you accept
- Automating a user account can conflict with Telegram's terms and may lead to limits or a ban.
  Use a dedicated account.
- Telegram is not an officially supported CCTV or archive service. Storage is not guaranteed forever and
  Telegram can remove content or accounts. The backup group protects against deleted messages, not against
  losing the account. Keep a second trusted admin in both groups.
- Uploads are limited per file (about 2 GB, about 4 GB with Premium). BondCam reads the limit from TDLib and
  refuses larger segments with a clear event. Use shorter segments for high bitrates.
- FloodWait: BondCam obeys every wait Telegram asks for through one global gate. Long waits delay uploads;
  recording continues.
- Forum topics: very many topics are unwieldy. See the strategy choices in Groups. Daily topics per camera
  reach about 366 per camera per year.
- Remote live viewing without a server is impossible. The remote options are the latest uploaded segment and
  the status message.

## What is not verified yet
The TDLib gateway was written from the public TDLib method names and could not be run against a live account in
the authoring environment. Before trusting the archive, test these in order, watching the Events screen:
1. Login: phone, code, optional two-step password; restart the app and confirm it stays logged in.
2. List groups: the forum groups show "Topics enabled".
3. Topic creation: record a short test; confirm a topic named like `2026-11-24 - Camera` appears in the primary
   group and again in the backup group.
4. Upload: the video appears in the topic, plays, and the caption contains a final line starting with `bc1|`.
5. Backup copy: the same video appears in the backup topic without being re-uploaded (it is a server-side copy).
6. Kill the app during an upload; restart; confirm the file is not uploaded twice.
7. Delete the topic in Telegram; confirm the next upload recreates it.
8. Download from Telegram on the Player screen; confirm the checksum check passes.
9. Daily database export: run "Back up yesterday now" in Diagnostics and confirm `latest_manifest.json` and the
   export files appear in the Database topic of both groups. Then restore on a second install.
10. Heartbeat: a viewer device logged into the same account reports when the recorder stops.

If any step fails on your TDLib build, the likely cause is a field that changed between TDLib versions. The
requests are built in `TdlibGateway.kt` and are easy to adjust.
