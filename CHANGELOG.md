# Changelog

## Stream from Telegram, camera filters, hiding navigation bar (app version unchanged: 1.3.0)
- Stream mode in the Gallery can now fetch footage from Telegram. "Fetch footage from Telegram" searches the Telegram group for videos, lists the ones that are not on this phone under "From Telegram" (for example footage uploaded before a reinstall), and streams them directly when tapped. Nothing is downloaded.
- In stream mode the filter chips are: All cameras, Kept, and one chip for every camera that is added, showing its saved name and the hashtag its footage was uploaded under (for example "Front Gate  #frontgate", "Back Yard  #backyard"). Choosing a camera filters the phone's list and asks Telegram for that hashtag (also the older #cam_ form). After the first fetch, changing the chip fetches again by itself. "Kept" is a mark on this phone, so it only filters the local list.
- Footage that only exists in Telegram is played through the stream server with the id tg.<chat>.<message>.
- The bottom navigation bar slides away while a list is scrolled down and comes back when it is scrolled up or another screen opens.
- Tests: RemoteStreamIdTest.

## v15.1 – Wording fix
- Groups, Topic organization: "One topic per day for all cameras" now says "~366 topics per year in total" (it said "per camera", which was wrong because all cameras share one topic a day). The other choices still say "per camera", and a count of 1 reads "1 topic", not "1 topics".

## v15.0 – Stream
- Gallery: new Stream button. In stream mode, tap a recording to play it straight from Telegram without downloading it (a recording that is still on the phone plays from the phone). A recording's menu also has Stream. Only the part you watch is fetched, and seeking works.
- How: the app runs a small HTTP server for itself (127.0.0.1) with Range support. The player reads from it, and each request is answered with exactly the bytes asked for, read from the phone or from Telegram (TDLib downloads the range, then reads it back). The first piece is ready quickly because the uploaded videos already have their index at the front (faststart).
- Same Wi-Fi: a switch, off by default (Settings, Streaming, and in stream mode), lets other devices on the same Wi-Fi watch in a browser. The page address is shown and can be copied. It lists the recordings and plays them. The link contains a random word that changes whenever BondCam restarts, so it cannot be guessed. With the switch off the server only listens on this phone.
- The server starts when something plays and stops about 30 seconds after the last viewer leaves, unless Wi-Fi sharing is on.
- Cleartext HTTP is allowed only to 127.0.0.1 and localhost (network security config). Everything else stays encrypted-only.
- Unchanged: records as .ts segments (safe against a crash or a power cut), remuxed and compressed to .mp4 with faststart for upload, so Telegram and browsers can stream them. Recording, compression and the upload queue are untouched.
- Tests: StreamRangeTest (Range header parsing) and StreamServerTest (whole file, ranges, 404, 416, HEAD, the list page).

## v14.2 – One topic per day, camera hashtags
- Telegram topics: one topic per day for all cameras is now the default ("2026-12-12 \u2022 All cameras"). A phone that still had the old default (one topic per camera per day) is moved to it once; picking another strategy in Groups and topics afterwards stays as picked. Existing topics are not touched; new uploads go to the day's shared topic.
- Captions: each file has its camera's saved name as a hashtag ("Front Gate" gives #frontgate, "Back Yard" gives #backyard) on the first line, then Start, End and Duration on their own lines. The old #cam_front_gate tag is gone. The machine line used for restore is unchanged.
- Recording, compression and the upload queue are unchanged.

## v14.1 – UI fixes
- Theme and segment-length selectors: short labels (System / Light / Dark / AMOLED, 15 / 30 / 45 / 60 min) and a layout that measures the real label width, so nothing is cut at any system font size. When the options do not fit in one row they wrap into two equal rows. No sliding pill any more, so labels cannot overlap while it moves.
- Screen switches: the default 700 ms cross-fade drew the old and the new screen half transparent on top of each other, which showed the previous screen's text as a faint ghost. The new screen now fades in over the old one in 140 ms (the old one stays solid underneath until it is gone), and every destination has an opaque full-size root.
- No change to recording, Stop, compression, the upload queue or Telegram.

## v14.0 – Screens rebuilt to match the HTML prototype
- Dashboard: the live card now shows "N of M cameras recording", the compression note, a clock chip, and a segment box (segment start, time left, recorded so far, progress). After Stop it turns amber with "N uploads left", Close now and Start again. "Finish setting up" is a progress ring with the next step. Cameras are rows with the latest picture, a coloured state chip and a chevron. Device health has the big battery tile, Free storage, Temperature, the Upload queue row, and a "latest segment" card with original and compressed size.
- Cameras tab: large cards with the latest picture, "REC / RECONNECTING / DISABLED" labels, a running timer, state chip, address and an on/off switch. "+ Add" pill in the header. Camera detail: picture, state and timer, Live preview and Sound buttons, "Why it is not recording" / "Switched off" notes, and a Connection card (address, transport, sound).
- Events tab: header with the number that needs a look and an "All" button (acknowledge all), All events / New only filter, cards with a coloured icon, a red dot while unseen, and an Acknowledge pill.
- Gallery: header with the recording count and the space used on the phone, plus Kept and Not uploaded yet filters.
- Settings tab: grouped cards like the prototype. Telegram login, Groups, Backup bot, Backup and restore, Upload queue and Heartbeat on top; segment length selector with the 2-minute safety note; compression, clean up after upload (with its warning), start after reboot, Wi-Fi only; Theme, Material You, Reduce motion, Device role, App lock; Setup guide, Diagnostics, Log. Storage, Network and Recording options moved under "More options".
- New shared building blocks: ProtoParts.kt (card, state chips, progress ring, camera picture, tab header, settings rows, segmented control, note box).
- New data: battery temperature, the sizes of the latest compressed upload, the newest picture of each camera.

## v13.7 – New icon, smaller app, clean up after upload, safer Stop (versionName 1.1.0, versionCode 2)
- New app icon: Bond, as an adaptive icon with a themed (monochrome) layer for Android 13+. The old placeholder icon is gone.
- Smaller app: R8 code and resource shrinking stay on; added a flat package layout for obfuscated classes, English and Bengali only for library strings, and removed build-only metadata from the APK.
- New switch in Settings, Storage: "Clean up after upload" (off by default). When Telegram has confirmed a video upload, the copy on the phone is deleted. Videos marked Keep and videos that failed to upload stay. There is no download or checksum check. With "Compress videos before upload" on, Telegram keeps only the smaller version.
- Fix: pressing Stop (or the service ending) left the last recording as a raw .ts file, so it never showed in the gallery or the upload queue until recording was started again. The last segment is now saved to the gallery on Stop.
- Stop now keeps uploading what was recorded before the service closes. If uploads cannot run for 3 minutes (no network, Wi-Fi only, low battery) it closes anyway and uploads continue later. Press Stop a second time to close at once. Pressing Stop when nothing is running just makes sure recording stays off.
- A segment that the camera does not close (a camera that sends keyframes rarely, so the file would grow past the chosen length) is now closed by force 2 minutes after the segment length, saved to the gallery and uploaded, and a new one starts.
- Start while Stop is still finishing the uploads cancels the stop and records again.
- Opening the app while recording is off but videos are still waiting for upload starts the service only to upload them, then it closes again.

## v13.6 – Camera or network loss
- When the camera or the Wi-Fi drops in the middle of a recording, the part recorded so far is saved on the phone and queued for upload, and a new recording starts by itself when the camera is back. Before, a stream that went silent without closing could keep the half-finished segment unsaved for a long time. A stall watchdog now stops the stream when the newest segment has not grown for 45 seconds and saves it immediately.
- Reconnecting: the wait between attempts is at most 20 seconds (was up to 60), so recording resumes soon after the camera returns. The Events list gets "Camera back online" with how long the break was; the Log says when the connection was lost, that the recording was saved and queued, and when it came back.
- Uploads: when the internet drops during an upload it is no longer counted as a failed attempt (it waits for the network and continues, without giving up after 8 drops). When the network comes back, uploads that were waiting out a retry delay start right away instead of after the delay (up to 15 minutes).

## v13.5 – Queue control, delete after stop, visible folder
- Delete after Stop now works. A stop or crash used to leave recordings marked "uploading" for ever, and Delete refused them ("still being recorded or uploaded"). Those leftovers are cleared when the app starts, a stopped upload now goes back to waiting (it stayed "Working" in the queue), and Delete only refuses a recording that is being written right now while the recorder runs. Deleting a recording that is uploading right now stops that upload first.
- Queue: press and hold any entry for Retry, Cancel, Remove from this list and Delete video from this phone. Cancel on a running upload now really stops it. Entries of a deleted recording are removed from the queue. While BondCam is stopped the queue says "Waiting (BondCam is stopped)" instead of "Working".
- Dashboard: the health and queue cards no longer disappear when the service is stopped or was ended by the system; they are refreshed in the background, and a line says that uploads are paused while stopped. If recording is switched on but the service is gone, opening the app starts it again. The Log now notes when the service starts, restarts or is destroyed.
- Visible folder: recordings can be saved in a normal "BondCam" folder at the top of the SD card (or internal storage) instead of the hidden Android/data folder. Settings, Storage shows the exact folder and a button to allow it (All files access); the dashboard shows a notice until it is allowed. New recordings use the new folder; older ones stay where they are and keep working. The recording and thumbnail folders have a .nomedia file so the phone gallery does not list half-written files.

## v13.1 – Why recording fails
- When a camera keeps showing Reconnecting, the camera screen (and the camera list) now says why: a plain hint (refused, wrong password, wrong path, TLS problem, timeout, storage, unreadable video) plus the recorder engine's own last lines with passwords masked (press and hold to copy). The Log screen also shows the exact ffmpeg command (tag Recorder, password masked) and up to 1500 characters of engine output.

## v13 – Black preview fix and bug audit
- Live preview: the picture is now drawn with a TextureView (a SurfaceView can stay black inside a Compose screen). On top of the picture a status line says what is happening: connecting, connected and waiting for the first picture, live with the video size, video format this phone cannot show, no video in the stream, or no picture after 12 seconds with what to try. A Try again button restarts the stream.
- The preview is muted by default (a phone camera next to the viewer howls); Sound on / off button added. The stream is closed when the app goes to the background and restarted when it comes back, so no hidden connection or sound keeps running.
- If the camera is being recorded and the preview stays black, the screen now says that many cameras allow only one viewer.
- The Log screen shows the preview details (tag Preview): player state, each track's video/audio format, video size, first picture, errors.
- Recording state: a camera is shown as Recording only after ffmpeg has really written data (it stays Connecting before). A wrong address or password is no longer shown as a healthy recording.
- Fixed: camera states could be lost when two cameras changed state at the same moment (the state map is now updated atomically).
- Camera edit: an address pasted into the address field but not applied is now applied when you press Test connection or Save.

## v12 – Log screen
- New: Settings, Tools, Log. A logcat inside the app: every line the app logs, newest at the bottom, colored by level (warnings and errors stand out), filter by All / Info / Warnings / Errors, search, Follow (auto-scroll), press-and-hold to select text, Copy (the filtered lines, to the clipboard), Share and Clear.
- Passwords, Telegram tokens and similar secrets are masked before a line is stored. The log is kept in memory only (last 3000 lines) and is empty after the app process ends. Nothing is written to a file or sent anywhere.
- Release builds now keep Info lines too (logcat still gets warnings and errors only), so there is something to read when a problem happens.
- Failure lines now say why. Test connection logs what happened and the most likely reason (no reply, wrong IP or port, needs RTSPS, wrong password, wrong path), the live preview bridge and player log their errors, and when a recording stops the log has the recorder engine's last output. Most other warnings now include the error message, not only the error class name.

## v11 – RTSPS fixes
- Camera address field: a ':' typed instead of '.' inside the IP (rtsps://192.168.10:141:8554/live) is now corrected for you; other invalid addresses get a clearer message with an example.
- Test connection: if the camera does not answer plain RTSP but answers RTSPS, the app turns Secure connection (RTSPS) on for you and says so. A wrong host still ends with the normal timeout (the test takes up to 10 seconds in that case).
- Live preview now works for rtsps:// cameras. A small bridge on 127.0.0.1 (this phone only) adds TLS between the built-in player and the camera. If the camera refuses the player, the preview says so instead of staying blank. Recording is unchanged.
- Shared socket code moved to RtspSockets.kt; new tests in RtspUrlTest.kt.

## v10 – RTSPS cameras
- New: cameras that only offer `rtsps://` (RTSP over TLS, for example phone camera apps showing rtsps://IP:8554/live) can be added. Camera edit has a Secure connection (RTSPS) switch and a "paste camera address" field that fills host, port, path and login from a full rtsp:// or rtsps:// address.
- Why the test said "camera did not answer in time": the app spoke plain RTSP to a TLS port, so the camera never replied. The test now also hints at the Secure switch.
- RTSPS test accepts self-signed certificates only for local-network cameras (private IP, .local); other hosts need a valid certificate.
- Database version 2 (cameras.secure, migrated automatically; existing cameras stay plain RTSP). DB export includes the flag.
- Recording engine dependency changed to ffmpeg-kit-lts-tls-16kb (TLS support for rtsps://). Recording only uses stream copy and remux, so nothing else changes.
- Live preview is not available for rtsps:// cameras (recording works).

## v9 – UI/UX cleanup
- Every screen that is not a bottom-bar tab now has a back arrow and no bottom bar.
- Settings is a short grouped list (Telegram and backup / Recording and uploads / App / Tools) with the current value under each row; each topic has its own page. Minutes and similar choices are chips instead of long radio lists.
- Groups screen only picks the primary and backup group; the bot token, check, full test, mirror and manual ID moved to a separate Backup bot screen with four cards.
- Dashboard: setup progress card (instead of an always-visible Setup button), tinted notice cards instead of loose red text, camera cards open the camera, empty state with Add camera.
- Diagnostics shows readable values (Wi-Fi, Normal/Warm/Hot, Logged in) instead of enum names. Queue no longer shows cryptic file id prefixes and has an empty state.
- Logout, reset Telegram data and remove bot token ask for confirmation.
- Shared components: NavRow, ChoiceRow, NoticeCard, EmptyState, ConfirmDialog. 50 new strings (English and Bangla).

## v8 – recheck fix
- Fixed: `TransferManager.kt` in v5–v7 had lost the video upload body and the start of `backupCopy` (bad edit). Restored from the v4 original and re-applied only the bot-copy branch inside `backupCopy`.
- Rechecked: function lists of all edited files against v4, stub-compiled all non-UI sources (telegram, backup, runtime, core) with no errors, resource keys (342 en / 342 bn) and XML validity.

## Bot setup made simpler (2026-11-27, later)
- New: "Run full test" in the bot section. Your account makes a topic and posts a message in the primary group, the same topic is made in the
  backup group, and the bot copies the message there. Every step shows OK or the exact reason it failed. If it passes, bot mode turns on.
- Group cards now show whether the bot is in each group (admin, member, or not in it), so no chat ID is needed. The manual ID field is
  only for a backup group your account is not in; its name is read from Telegram, no need to type it.
- The saved bot token is shown as "Token saved for @bot (hidden)". The field was cleared after saving, which looked like the token vanished.
- The bot buttons have their own busy flag and a time limit, so a slow Telegram call can no longer grey out the whole screen.

## Telegram login not surviving a restart (2026-11-27)
- Starting Telegram is now serialized across the app (login screen, background keep-alive and the recording service could start it at the
  same moment and generate two different database keys, which makes a saved login unreadable).
- BondCam now remembers that a login was completed. If the next start finds no login anyway, or TDLib cannot open the saved data, the
  Events list and the login screen say so, with the reason, and offer "Reset Telegram data and log in again".
- A start failure is shown (Events + login screen) instead of silently showing the login form.
- Not confirmed on a device: the exact cause of the logout seen after swiping the app away.

## Bot backup, separate databases, Telegram stability (2026-11-26, second round)
- New: optional backup bot. Your account uploads to the main group; the bot copies every file into the backup group, creates the same
  topics there and receives the database exports. Settings, Telegram groups: token, test, switch, mirror topics, backup group by ID.
- New: Backup and restore screen (Settings). Back up both databases now; restore the main-group database, the backup-group database or
  both, for the last 30/90/365 days or everything. Restore reads all monthly manifests, not only the latest.
- New: Bangla translation.
- Telegram login: starting TDLib is now serialized (two clients on one database could close each other and look like a logout), events of
  a stale client are ignored, "connecting" is shown instead of "not logged in" while the saved login loads, and if Telegram really ends
  the session the app now says so (event + login screen) with the reason.
- Fixed: restore only found the current month's exports.

## After first device test (2026-11-26)
- Fixed: a phone without an SD card showed "Recording paused to protect the phone (too hot...)". Missing storage was counted as 0 bytes free
  and treated as an emergency. Missing storage is now reported on its own, and "Fall back to internal storage" is on by default.
- Emergency messages now say the real reason (hot phone, battery, or low free space).
- Fixed: Telegram looked logged out after the app was reopened or the process restarted. TDLib is now started when the app starts
  (not only when recording starts) and restarted if its client closes.

## 1.0.0 (unreleased, not yet built)
- Cameras with encrypted credentials, RTSP test and live preview
- Engine A recording through FFmpegKit (auto-downloaded from Maven Central) or an ffmpeg executable, crash recovery, faststart remux, checksums, thumbnails
- Telegram user client through TDLib JSON (reflective, TDLib auto-downloaded from JitPack, works with or without JsonClient), login and group setup
- Persistent idempotent upload queue and server-side backup copy with verification
- Forum topic strategies, captions with machine line, global FloodWait gate
- Daily database export and manifest-based restore
- Health monitor, safety policy, heartbeat and viewer dead-man alert
- Gallery, player, downloads, MediaStore save and share
- App lock, secure screen, encrypted secret store, log redaction
- Capacity planner and diagnostics
