# Pro-Mist glow, Leica frames & Photobooth studio

**Patch name:** `Pro-Mist glow, Leica frames & Photobooth studio` · **Default:** `ON` (defaults **OFF** in Settings) · **In-App Settings:** `Live` (under **CAMERA & MEDIA**)

Adds optical highlight-threshold Pro-Mist halation bloom (`1/8`, `1/4`, `1/2`), Leica archival & 35mm Kodak film frames for captured and uploaded photos, and an interactive in-app Photobooth collage studio exporting `1440×1440` JPEGs directly to `DCIM/Locket`.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (shared photo pipeline + Settings studio launcher) -> `LocketPhotoProcessor` + `LocketPhotoboothDialog`

## Options

| Option | Key | Default | Description |
|---|---|---|---|
| **Default Pro-Mist bloom** | `proMistBloom` | `off` | Optical highlight halation bloom strength (`off`, `mist_1_8`, `mist_1_4`, `mist_1_2`) |
| **Default archival camera frame** | `archivalCameraFrame` | `off` | Archival border rendered around captured/uploaded photos (`off`, `leica_white`, `leica_black`, `film_35mm`) |

## How it works

1. **Optical Pro-Mist bloom (`LocketPhotoProcessor`):**
   - Extracts bright highlights above a luminance threshold, blurs them cleanly, and blends them back with `PorterDuff.Mode.SCREEN` to recreate physical Black Pro-Mist `1/8`, `1/4`, or `1/2` diffusion glass.
2. **Archival Leica & 35mm film frames:**
   - Wraps photos in either a Leica White Archival card, Leica Darkroom Black card, or 35mm Kodak sprocket film strip with date/camera metadata typography.
3. **Interactive Photobooth Collage Studio (`LocketPhotoboothDialog`):**
   - Launch from **Locket Patches → CAMERA & MEDIA → Open Photobooth Collage Studio** to pick gallery photos and compose `2×2`, `1×2`, `4-Strip`, or `Polaroid Duo` collages with optional frames and filters, saved at `1440×1440` JPEG into `DCIM/Locket` ready for upload.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
