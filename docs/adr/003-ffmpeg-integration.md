# ADR 003 - FFmpeg integration

Status: accepted, 2026-11-24. Exact tag pinned in Phase 3.

## Context
FFmpegKit was retired by its author in April 2025 and its original Maven artifacts were
removed. Community forks exist, some with their own paid tiers, mixed provenance and
different ABI coverage. Stream-copy RTSP recording, segmenting and remuxing realistically
need FFmpeg.

## Decision
- All FFmpeg use sits behind a MediaToolkit interface (probe, recordSegments,
  remuxFaststart, thumbnail, clip, transcode). Nothing else imports an FFmpeg class.
- Release target: self-built FFmpeg, LGPL only (no --enable-gpl, no --enable-nonfree),
  16 KB aligned, loaded through JNI or from the native library directory.
- Development stopgap: one pinned community fork, LGPL variant only, checksum-verified,
  arm64-v8a only, clearly marked in code and docs as temporary.
- Media3 (ExoPlayer, including RTSP source) is used for preview and playback, not recording.

## Consequences
- If H.264 hardware transcoding is needed, MediaCodec is used through the interface.
- Open-source licenses screen must list FFmpeg (LGPL) and any codec libraries.
