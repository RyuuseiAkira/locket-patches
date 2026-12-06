# Video GPU filters, date stamp & no-crop

**Patch name:** `Video GPU filters, date stamp & no-crop` · **Default:** `ON` · **In-App Settings:** `Live` (under **CAMERA & MEDIA**)

Applies your active GPU film color filters, Retro Film Date Stamp, or No-Crop letterbox fit directly onto recorded and uploaded videos inside Media3's OpenGL ES pipeline — while preserving video audio and audio-aware bitrate budgeting.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (Media3 `VideoTransformer.cropVideo`, `DefaultShaderProgram.drawFrame` / `uRgbMatrix`, `OverlayEffect` + `BitmapOverlay`, `Presentation` layout, `PlayerView`) -> `LocketVideoHelper`

## Options

| Option | Key | Default | Description |
|---|---|---|---|
| **Sync active camera filter to videos** | `syncVideoFilter` | `true` | Applies your active GPU film filter (`LocketPhotoProcessor` color matrix) to recorded and uploaded videos |
| **Imprint Retro Date Stamp on videos** | `syncVideoDateStamp` | `true` | Overlays your Retro Film Date Stamp onto video frames whenever **Retro film date stamp** is enabled |
| **Default No-Crop video fit** | `videoNoCropFit` | `false` | Fits portrait/landscape uploaded videos uncropped inside a `1:1` square (`LAYOUT_SCALE_TO_FIT`) instead of center-cropping |

## How it works

1. **Zero-extra-pass GPU color filters (`uRgbMatrix`):**
   - Hooks Media3 `DefaultShaderProgram.drawFrame` right before `GlProgram.setFloatsUniform("uRgbMatrix", float[16])` so all 15 film color presets run inside Media3's existing OpenGL shader pass with zero additional frame copies.
2. **GPU Retro Date Stamp overlay (`OverlayEffect` + `BitmapOverlay`):**
   - Dynamically resolves Media3's `OverlayEffect` and `BitmapOverlay` classes (no hardcoded R8 names) and appends a static-bitmap date stamp overlay to `Effects`'s `videoEffects` list whenever both **Retro film date stamp** and **Imprint Retro Date Stamp on videos** are active.
3. **No-Crop `Presentation` layout & audio preservation:**
   - Switches Media3 `Presentation`'s layout argument from center-crop to `LAYOUT_SCALE_TO_FIT (0)` when **Video No-Crop Fit** is enabled, and preserves full audio tracks alongside the `10.0 MB` passthrough / `9.2 MB` audio-aware adaptive bitrate pipeline from **Upload videos from camera roll** and **Lossless square video passthrough**.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0), building on empirical Media3 / Firebase Storage `10 MiB` upload research from [toidicakhia/morphe-app-patches](https://github.com/toidicakhia/morphe-app-patches) (GPL-3.0).
