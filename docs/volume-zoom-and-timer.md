# Volume zoom & self-timer

**Patch name:** `Volume zoom & self-timer` · **Default:** `ON` · **In-App Settings:** `Live` (under **CAMERA & MEDIA**)

Repurposes the hardware Volume Up / Down keys on the live camera viewfinder into zoom controls (or lets you switch live back to stock shutter or normal Android media volume), and adds a live `3 / 5 / 10 s` camera self-timer with an animated viewfinder countdown HUD.

## How it works

1. **Volume rocker (`VolumeButtonModule.handleKeyEvent` + `useVolumeKeys` + `Home`):**
   - **Zoom stops (custom)** *(default)* — Volume Up / Down steps through your configured `Extended zoom tap stops` (e.g. `0.5× ↔ 1× ↔ 2× ↔ 3×`, clamped to `[device.minZoom, device.maxZoom]`) via `zoom.set(withTiming(target, { duration: 150 }))`, keeping both the Nitro camera lens and Locket's zoom pill in sync.
   - **Smooth zoom (±0.5×)** — Volume Up / Down steps zoom smoothly by `±0.5×` (supports holding the key to keep stepping).
   - **Stock shutter** — Restores stock Locket tap-photo / hold-video volume shutter behavior.
   - **System volume** — Stops Locket from consuming volume keys so Android controls media volume normally.
2. **Camera self-timer (`Home` capture wrapper + `LocketGridDrawable`):**
   - Relocates `Home`'s capture wrapper (`fn#52298`) to an isolated tail (leaving the shared bytecode untouched for other callers).
   - Syncs the selected timer duration live via `VolumeKeyEvent` (`{ type: "timer", value: sec }`).
   - Draws a 60 fps gold countdown ring and bold centered digit on `PreviewView.getOverlay()` (never appears in photos, works even when grid lines are off). Tapping the shutter again mid-countdown cancels the capture cleanly.

## Options

| Option | Type | Default | Apply | Description |
| :--- | :--- | :--- | :--- | :--- |
| `volumeKeyAction` / **Volume rocker action** | Preset choice | `zoom_stops` | **Live** | `Zoom stops (custom)`, `Smooth zoom (±0.5×)`, `Stock shutter`, or `System volume` |
| `selfTimerSec` / **Camera self-timer** | Preset choice | `0` (`Off`) | **Live** | `Off`, `3 seconds`, `5 seconds`, or `10 seconds` |
