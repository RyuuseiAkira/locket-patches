# Camera brightness boost

**Patch name:** `Camera brightness boost` · **Default:** `ON` (defaults **OFF** in Settings) · **In-App Settings:** `Live` (under **CAMERA & MEDIA**)

Adds a 1-tap maximum screen brightness boost — handy as a night selfie fill-light or QR scanner helper — controllable from both Locket Patches Settings and the frosted camera viewfinder drawer.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (`LocketLifecycle.refreshWindowFlags` + `LocketGridDrawable` viewfinder drawer via `HybridPreviewViewManager` & `MainActivity.dispatchTouchEvent`)

## How it works

1. Idempotently attaches `LocketGridDrawable` to `HybridPreviewViewManager` and `MainActivity.dispatchTouchEvent` so the camera viewfinder drawer (`^`) exposes a live brightness boost toggle alongside Grid, Timer, Mic, and EV controls.
2. When enabled live in **Locket Patches → CAMERA & MEDIA** (or toggled from the viewfinder drawer), `LocketLifecycle` applies maximum window brightness (`screenBrightness = 1.0f`) to Locket's active `Activity` window without modifying system-wide brightness settings.
3. Turning it off (or leaving Locket) immediately restores the system's default automatic brightness (`BRIGHTNESS_OVERRIDE_NONE`). Starts **OFF** in Settings.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
