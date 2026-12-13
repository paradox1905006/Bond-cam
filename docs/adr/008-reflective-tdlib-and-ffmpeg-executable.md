# ADR 008 - TDLib through reflection, ffmpeg as an executable

Status: accepted, 2026-11-24. Refines ADR 002 and ADR 003.

## Context
The build is produced without network access to Maven or the Android SDK, and the final APK has to build
on the owner's machine. TDLib's Java classes (TdApi) change constructors between releases, and the
FFmpegKit ecosystem is fragmented after the original project was retired. Compiling against either would
make the project fail to build whenever the supplied version differs from the one assumed here.

## Decision
- Telegram: TdlibGateway talks to TDLib's JSON interface (org.drinkless.tdlib.JsonClient) through reflection.
  Requests are JSON objects with @type, so TdApi is never referenced. If the class is absent the app
  uses UnavailableGateway and says so in the UI. Fields that moved between TDLib versions (forum topic ids)
  are sent in both the old and the new form.
- Recording: ProcessFfmpegToolkit runs an ffmpeg executable shipped as jniLibs/<abi>/libffmpeg.so (the only
  place Android lets an app execute a file from). No ffmpeg API classes are linked. Without the binary,
  recording is reported as unavailable and nothing is faked.
- Both are optional at build time and detected at run time, so the project always compiles.

## Consequences
- The user supplies two binaries (see docs/BUILD_AND_SETUP.md). Both should be built from source, LGPL only,
  16 KB page aligned.
- The TDLib gateway was written against documented method names and has not been run against a live
  account here. docs/TELEGRAM_RISKS.md lists what to verify first.
- Process-based ffmpeg cannot report per-frame statistics. Segment boundaries are detected by watching the
  output directory.

## Update 2026-11-25
- TDLib: many Android builds (including the one Gradle now downloads) ship Client/TdApi but not JsonClient. TdTransport.kt keeps the JSON
  gateway and converts JSON to and from TdApi by reflection when JsonClient is missing. TdApi is still never referenced by name in code.
- FFmpeg: FfmpegKitToolkit (FFmpegKit AAR from Maven Central, reflective) is used when no libffmpeg.so executable is present.
