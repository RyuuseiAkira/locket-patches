# Extended zoom tap stops

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Hermes HBC v96 (`assets/index.android.bundle`) + Dalvik (`classes4.dex`) + `LocketPatchesRuntime`

## Mechanism

Guarded behind `RNFBConfigModule["neutralZoom"]` (JS) and `LocketPatchesSettings.isActive("zoom_tap_stops")` (native):

1. **Multi-Stop Zoom Pill (`getNextZoomValue`):** Relocates `getNextZoomValue(neutralZoom, currentZoom, minZoom)` to cycle `minZoom (<1x only) → 1x → 2x → 3x → (4x | 5x) → wrap` up to the configured `maxZoom` stop instead of toggling only between ultrawide and `1x`.
2. **Hardware Lens Clamp (`HybridCameraControllerSpec.setZoom(D)`):** Dynamically locates the CameraX controller subclass and clamps requested zoom values to `[getMinZoom(), getMaxZoom()]` before dispatching to CameraX so tapping higher stops on lenses with lower maximum zoom never throws `` `zoom` is out of range! ``.

## Options

- **`maxZoomStop`** (`Int`, default: `3`, range `2–5`): Highest zoom multiplier reached when tapping the zoom pill (customizable in **Locket Patches** Settings, `Restart`).

## Notes

- Enabled by default (`default: true`), toggleable in **Locket Patches** (`Restart` required for JS stop changes; DEX range clamp is live).
