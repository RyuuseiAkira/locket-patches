# Retro film date stamp

**Patch name:** `Retro film date stamp` · **Default:** `ON` (defaults **OFF** in Settings) · **In-App Settings:** `Live` (under **CAMERA & MEDIA**)

Imprints a glowing 90s quartz film-camera date stamp (e.g. `'26 12 06`) onto captured camera snapshots and uploaded Moment photos with customizable format, corner placement, and LED glow color.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (Nitro `Image` / `ImageManipulator` photo pipeline) -> `LocketPhotoProcessor`

## Options

| Option | Key | Default | Description |
|---|---|---|---|
| **Default date stamp style** | `dateStampStyle` | `film_yy_mm_dd` | Format of the film date imprint (`film_yy_mm_dd` = `'26 12 06`, `film_dd_mm_yy` = `06.12.26`, `film_datetime` = `'26 12 06  20:30`, `minimal_white` = `2026.12.06`) |
| **Default date stamp corner** | `dateStampPosition` | `bottom_right` | Corner placement (`bottom_right`, `bottom_left`, `top_right`, `top_left`) |
| **Default LED glow color** | `dateStampColor` | `amber` | Quartz LED glow color (`amber`, `gold`, `white`, `red`, `cyan`) |

## How it works

1. **Photo pipeline imprint (`LocketPhotoProcessor`):**
   - Hooks the shared native Bitmap save/upload pipeline to draw a dual-pass glowing monospace date stamp (soft halo blur + sharp quartz core) onto captured camera photos and gallery uploads.
2. **Video sync compatibility:**
   - When **Video GPU filters, date stamp & no-crop** is also active with **Imprint Retro Date Stamp on videos** enabled, the exact same style, corner, and glow color automatically carry over to recorded and uploaded videos via Media3 `OverlayEffect`.
3. **Live customization:**
   - Starts **OFF** in **Locket Patches → CAMERA & MEDIA**. All style, corner, and color changes take effect live on the very next capture without restarting.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
