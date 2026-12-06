# Lossless square video passthrough

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (`VideoTransformer.cropVideo`, completion listener, Media3 `DefaultEncoderFactory`) + `LocketVideoHelper`

## Mechanism

- Hooks `VideoTransformer.cropVideo(String, double, double, Promise)` right after `File.createTempFile` and target dimension conversion.
- Inspects the local source video via `MediaMetadataRetriever` (accounting for `90`/`270`-degree rotation metadata) and file size.
- When the source video is already silent (`!hasAudio`, or when audio stripping is paused), `displayedW == targetW`, `displayedH == targetH`, and `source.length() <= 4.9 MB` (`4_900_000 B`, safely below Locket's `5 MiB` Firebase Storage upload limit), stream-copies the source directly into `outputFile` (`64 KiB` buffer) and resolves React Native's `Promise` with `{ path, durationMs }`, skipping Media3 re-encoding completely. Square videos that contain an audio track route through Media3 so audio is cleanly stripped.
- On any audio track needing stripping, dimension/size mismatch, passthrough toggle OFF, or I/O error, cleans up partial output and falls back seamlessly to Media3 `Transformer` (where the shared hooks strip audio via `EditedMediaItem.Builder.setRemoveAudio(true)`, apply adaptive bitrate capping against a `4.4 MB` total budget when **High-quality media** is active or **Upload videos from camera roll** is applied, and log the final `.mp4` output size via `LocketVideoHelper.onTranscodeCompleted(File)`).
- Enabled by default (`default: true`), toggleable live in **Locket Patches** (`Live`).
