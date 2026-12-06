# Pro exposure (EV), focus ring & dual-lens filters

**Patch name:** `Pro exposure (EV), focus ring & dual-lens filters` · **Default:** `ON` · **In-App Settings:** `Live` (under **CAMERA & MEDIA**)

Adds live hardware EV exposure compensation (`-2.0` to `+2.0 EV`), a viewfinder EV quick-cycle button, an animated iOS-gold Tap-to-Focus reticle HUD, and automatic separate Front (selfie) vs Back camera filter presets.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (concrete VisionCamera Nitro `HybridCameraControllerSpec.<init>` & `focusTo` + `LocketGridDrawable` overlay) -> `LocketCameraProController` + `LocketPhotoProcessor`

## Options

| Option | Key | Default | Description |
|---|---|---|---|
| **Default exposure bias (0.1 EV steps)** | `defaultExposureEvTenths` | `0` | Hardware EV exposure compensation in tenths (`-20` = `-2.0 EV` .. `0` = Auto .. `+20` = `+2.0 EV`) |
| **Show viewfinder EV exposure button** | `showExposureButton` | `true` | Displays a live EV exposure cycle button inside the camera viewfinder drawer |
| **Show golden Tap-to-Focus reticle** | `showFocusRingHud` | `true` | Draws an animated golden focus square when tapping the viewfinder |
| **Front (selfie) camera filter preset** | `frontCameraFilterPreset` | `same` | Optional dedicated filter applied automatically when switching to the front selfie camera (`same`, `none`, or any of the 15 GPU film presets) |

## How it works

1. **Nitro camera controller capture & dual-lens detection (`LocketCameraProController.onControllerCreated`):**
   - Dynamically locates the concrete VisionCamera Nitro `HybridCameraControllerSpec` implementation (matching `setZoom(D)Promise`) and hooks `<init>` to retain a weak reference to the active controller, detect `CameraPosition.FRONT` vs `BACK` to auto-switch the active `LocketPhotoProcessor` filter preset, and apply the configured hardware exposure bias clamped to sensor range.
2. **Tap-to-Focus reticle HUD (`LocketCameraProController.onFocusTriggered`):**
   - Hooks `focusTo(HybridMeteringPointSpec, FocusOptions)` to notify `LocketGridDrawable` of the tap coordinates and animate a golden focus square on the viewfinder overlay (never baked into captured photos).
3. **Live EV drawer button:**
   - Adds a quick-cycle EV button to the frosted viewfinder drawer (`^`), updating hardware exposure compensation live without restarting.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
