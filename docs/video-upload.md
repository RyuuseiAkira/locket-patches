# Upload videos from camera roll

Allows selecting and uploading videos from Android's system photo picker / gallery alongside photos using Locket's camera-roll button.

## How it works

Locket normally restricts `expo-image-picker` (`launchImageLibraryAsync`) to `MediaTypeOptions.Images` inside `useCameraRoll` and forwards every selected asset as `MediaTypes.cameraRollImage` (`HomeImageCrop`).

This patch applies three coordinated changes inside the Hermes bytecode bundle (`assets/index.android.bundle`):

1. **Allow videos in picker**: Rewrites `MediaTypeOptions.Images` to `MediaTypeOptions.All` in `useCameraRoll`'s module initializer.
2. **Preserve picked media type & raise pre-transcode limit**: Tags the picker callback payload with `fileType: asset.type` in-place inside `openCameraRoll`, and raises the pre-transcode file-size check from `100 MiB` to `512 MiB`.
3. **Route videos through native Media3 transcoding**: Relocates `Home`'s `useCameraRoll` `onSuccess` callback to route `fileType === 'video'` (with the `file://` URI scheme stripped cleanly to satisfy `VideoThumbnails.getThumbnailAsync`) into `Home`'s existing `onRecordingFinished` handler, running Locket's native Media3 `VideoTransformer.cropVideo` (720x720 center-cropped MP4), `HomeCapturedVideo` preview, overlays/captions, thumbnail generation, and Firebase Storage moment upload.

In addition, this patch installs the shared idempotent Dalvik Media3 hooks (`VideoTransformer.cropVideo`, `VideoTransformer` completion listener, and Media3 `DefaultEncoderFactory` via `installVideoTransformerAndEncoderHooks()`) so gallery uploads always strip unused audio tracks, receive adaptive bitrate capping, and emit post-transcode size telemetry even when **High-quality media** and **Lossless square video passthrough** are disabled:

- **Automatic audio stripping (`EditedMediaItem.Builder.setRemoveAudio(true)`)**: Stock Locket records silent camera videos (`enableAudio: false`) and hardcodes `muted: true` on all video players. Right before `EditedMediaItem.Builder.build()` inside `VideoTransformer.cropVideo`, the hook invokes `setRemoveAudio(true)` (when not paused), allocating 100% of the upload budget to video and avoiding wasted audio bytes. Square gallery videos containing audio bypass lossless passthrough so their audio track is stripped too.
- **`4.4 MB` adaptive video budget**: Probes duration (`MediaMetadataRetriever`) and video track bitrate and frame rate (`MediaExtractor`), subtracting `80 KB` MP4 container overhead from the `4.4 MB` (`4_400_000 B`) upload budget (`300 kbps–6 Mbps` video clamp). Small or short clips whose expected uncapped Media3 rate already fits within the budget (and whose source is `<= 4.9 MB`) stay uncapped to prevent bitrate bloat, while longer, high-bitrate, or `60 fps` clips are capped to stay strictly under Firebase Storage's `5 MiB` upload limit.
- **Post-transcode size telemetry**: Hooks `VideoTransformer`'s completion listener (`onCompleted`) to call `LocketVideoHelper.onTranscodeCompleted(File)`, logging actual finished `.mp4` output sizes in **Locket Patches → Export logs** and warning if an output exceeds `4.9 MB`.

Picked images continue through the original `HomeImageCrop` path unchanged.

- Depends on **Unlock Gold** and signature spoofing so the `camera_roll` feature gate is unlocked on the Home screen.
- Enabled by default (`default = true`).
