# Build and setup

## 1. Build the app
1. Open the project folder in a current Android Studio (JDK 17 or newer) and let Gradle sync.
   The Gradle wrapper JAR is not included; Android Studio creates it, or run `gradle wrapper` once.
2. If sync reports a version problem, edit `gradle/libs.versions.toml`. Keep Kotlin, KSP and Hilt in step
   (see ADR 007).
3. Build and test:
   - `./gradlew assembleDebug`
   - `./gradlew testDebugUnitTest`
   - `./gradlew lint`
   - `./gradlew :core:database:connectedDebugAndroidTest` (needs a device or emulator)
4. After the first successful build commit the generated files in `core/database/schemas/` (`1.json`, and `2.json` for the
   current version 2). Every later schema change needs a migration and a test.

The app compiles and starts without the two binaries below. It then tells you exactly what is missing.

## 2. Recording engine (needed for recording)
Gradle downloads the FFmpegKit AAR (`io.github.jamaismagic.ffmpeg:ffmpeg-kit-lts-tls-16kb`) from Maven Central on sync, so recording
works with no manual step. The TLS variant is used so `rtsps://` cameras can be recorded; if recording an RTSPS camera fails while the
connection test passes, switch the artifact in `gradle/libs.versions.toml` to another TLS-enabled FFmpegKit build or use your own
ffmpeg built with OpenSSL or GnuTLS. It is a community build (LGPL, 16 KB aligned); check its licence and provenance before a public release.
If you also add your own `libffmpeg.so` below, the executable is used instead.

### Optional: your own ffmpeg binary (preferred for release, ADR 003)
Put an ffmpeg executable for each ABI you target at
`app/src/main/jniLibs/arm64-v8a/libffmpeg.so` (and `armeabi-v7a` if you need it). The file is a normal
executable renamed to look like a library, because Android only runs files from the native library directory.

Requirements:
- Built for Android (bionic), position independent, with the `segment` and `mpegts` muxers, `mp4` muxer,
  the `rtsp` demuxer and the H.264/H.265/AAC parsers and bitstream filters (`aac_adtstoasc`).
- LGPL only: no `--enable-gpl`, no `--enable-nonfree`. Stream copy needs no encoder libraries.
- 16 KB page aligned. Check with `llvm-readelf -l libffmpeg.so` and confirm every LOAD segment has Align 0x4000.
- Build it yourself from the official FFmpeg source with the Android NDK (r28 or newer) so you know what is
  inside. Prebuilt binaries from third parties are your call; check their licence and provenance.

Test it on the phone: `adb shell /data/app/.../lib/arm64/libffmpeg.so -version` (the path is shown in
`adb shell pm path com.dparadox.bondcam.debug` plus `/lib/arm64`). Diagnostics in the app also shows whether
the engine is found.

## 3. TDLib (needed for Telegram)
Gradle downloads a community prebuilt TDLib (`com.github.fazilus:tdlib-android:1.8.61`, JitPack) on sync, the same artifact Paradox
Uploader uses. Nothing to add by hand. It is third-party native code that will hold your Telegram session, and it was NOT verified
to contain `JsonClient` or 16 KB aligned libraries when this was set up: check Diagnostics on the phone after the first install.
If the build has no `JsonClient`, the app falls back to TDLib's standard `Client`/`TdApi` classes through a reflective JSON adapter
(`telegram/TdTransport.kt`), so any TDLib Android build works.
For a release you trust more, build TDLib yourself as below and put the AAR in `app/libs/` (remove the Gradle line first).

### Optional: your own TDLib build
Provide TDLib built from the official `tdlib/td` repository (its `example/android` scripts) with the Android
NDK (r28 or newer), pinned to one commit you record in your notes.

Drop the resulting AAR (or JAR plus `jniLibs`) into `app/libs/`. It must contain the class
`org.drinkless.tdlib.JsonClient` and `libtdjni.so` for your ABI. The app loads it by reflection.

If your build does not contain `JsonClient`, add `JsonClient.java` from `td/example/java/org/drinkless/tdlib/`
to the TDLib Java module and rebuild it. The same `libtdjni.so` provides its native methods.
Verify 16 KB alignment of `libtdjni.so` the same way as ffmpeg.

## 4. Telegram preparation
1. Create or use a dedicated Telegram account. Do not use your personal one.
2. Get `api_id` and `api_hash` for it at my.telegram.org. You type them into the app; they are stored
   encrypted on the phone and are not part of the APK.
3. Create two private supergroups, turn Topics on in both, and make the dedicated account an admin that can
   post and manage topics. Add a trusted second admin to both groups so the archive survives losing the account.
4. In the app: Settings, Telegram and backup, Login, then Groups and topics. Choose primary and backup (they must be different groups).

## 5. Phone preparation
- Dedicated phone, always plugged in, with an SD card if possible.
- Setup screen: allow notifications and exempt BondCam from battery optimization.
- Phone makers such as Xiaomi, Realme, Oppo, Vivo and Samsung add their own background limits. Set BondCam to
  autostart and unrestricted battery use, lock it in the recents list, then reboot the phone and confirm that
  recording resumes by itself.
- Give the camera a fixed IP address on your router.

## 6. Release signing
Create `keystore.properties` in the project root (it is git-ignored) with `storeFile`, `storePassword`,
`keyAlias`, `keyPassword`, or set `BONDCAM_STORE_FILE`, `BONDCAM_STORE_PASSWORD`, `BONDCAM_KEY_ALIAS`,
`BONDCAM_KEY_PASSWORD`. Then run `./gradlew assembleRelease`. Without them the release APK is unsigned.
Never commit a keystore.
