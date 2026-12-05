# Camera grid overlay

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (`classes4.dex`) + `LocketGridDrawable`

## Mechanism

Guarded live behind `LocketPatchesSettings.isActive("camera_grid_overlay")`:

1. **PreviewView ViewOverlay Attachment (`HybridPreviewViewManager.createViewInstance`):** Attaches `LocketGridDrawable` directly to `PreviewView.getOverlay()` and keeps bounds synchronized via an `OnLayoutChangeListener`.
2. **Safe Lifecycle Reverse (`HybridPreviewViewManager.onDropViewInstance`):** Detaches the overlay drawable and removes the layout listener when React Native drops the camera view.
3. **Zero Photo Contamination:** Drawing inside `ViewOverlay` survives CameraX `removeAllViews()` re-initialization, consumes zero touch events, and is excluded from captured photos, `getBitmap()`, and `PixelCopy`.

## Options

- **`gridStyle`** (`String`, default: `thirds`): Composition guide (`thirds`, `grid4`, `golden`, `crosshair`) — live customizable in **Locket Patches** Settings.
- **`gridOpacityPct`** (`Int`, default: `40`, range `15–90`): Grid line opacity — live customizable in Settings.

## Notes

- Included by default (`default: true`), **disabled by default in Settings** (`Live` — takes effect immediately without restarting).
