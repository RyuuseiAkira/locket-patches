# Live camera filters (iOS & Film)

**Patch name:** `Live camera filters (iOS & Film)` · **Default:** `ON` (defaults **OFF** in Settings) · **In-App Settings:** `Live` (under **CAMERA & MEDIA**)

Adds 15 curated real-time GPU camera color filters (iOS Vivid, Fuji Classic, Golden Hour, Cool Tokyo, B&W Noir, Pastel Dream, Kodak 90s, Moody Night, Peach Glow, CPM35 Film, D Classic, GRD R, Soft Pink, CineTeal, and Disposable 98 — plus Original) rendered live on the camera preview and baked identically into captured snapshots and gallery uploads.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (`PreviewView` TextureView / `RenderEffect` on API 31+, `PlayerView` TextureView mode, `LocketGridDrawable` viewfinder drawer, Nitro `Image` / `ImageManipulator` photo pipeline) + Hermes (`ViewfinderDrawerStageSync`) -> `LocketPhotoProcessor`

## Options

| Option | Key | Default | Description |
|---|---|---|---|
| **Default camera filter** | `defaultFilter` | `none` | Initial color filter preset applied on camera preview and photos (`none`, `ios_vivid`, `fuji_classic`, `golden_hour`, `cool_tokyo`, `bw_noir`, `pastel_dream`, `kodak_90s`, `moody_night`, `peach_glow`, `cpm35`, `d_classic`, `grd_r`, `soft_pink`, `cine_teal`, `disposable`) |
| **Show viewfinder filter button** | `showFilterQuickButton` | `true` | Adds a 3-ring filter quick-cycle button inside the frosted camera drawer (tap to cycle filters, long-press to reset to Original) |
| **Default filter intensity (%)** | `filterIntensityPct` | `100` | Blend strength of the active GPU filter on preview and photos (`20–100%`, choices `25`, `50`, `75`, `100`, live adjustable) |
| **Analog film grain & vignette** | `filmEffect` | `off` | Optional darkroom vignette and/or 35mm film grain applied to captured and gallery photos (`off`, `vignette`, `grain`, `analog`) |

## How it works

1. **Live GPU preview (`RenderEffect` on Android 12+):**
   - Switches CameraX `PreviewView` to `COMPATIBLE` (`TextureView`) mode on API 31+ so `View.setRenderEffect` applies the active `ColorMatrixColorFilter` at full frame rate with zero CPU overhead, while keeping Media3 `PlayerView` in `TextureView` mode so video review is never occluded.
2. **Viewfinder quick-cycle drawer (`LocketGridDrawable`):**
   - Attaches a live filter button (`BTN_FILTER`) to the frosted viewfinder drawer (`^`) alongside Grid, Timer, Mic, EV, and Brightness. Tap to cycle through the 15 film presets or hold to reset to Original; pairs with **Pro exposure (EV), focus ring & dual-lens filters** for automatic front/back camera filter switching.
3. **Single-pass capture & upload bake (`LocketPhotoProcessor`):**
   - Hooks Nitro `Image.saveToFile` and `ImageManipulator` so the chosen filter preset, blend intensity, and analog grain/vignette are baked identically once per captured photo or gallery upload.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
