# Always-on flash (hold icon)

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Hermes HBC v96 (`Home`, `onToggleFlash`, flash state reducer, camera flip timeout callback, `captureStage` effect, `HomeCameraView`, `CameraOverlayButton`, `CameraOverlayFlashButton`, `IconButton`, and fallback flash button) + `LocketPatchesRuntime` (`RNFBConfigModule`)

## Behavior

1. **Short Tap vs. Long Press:**
   - **Short tap (stock):** cycles normal capture flash `off` ↔ `on`, or turns latched `torch` directly back `off` in a single tap.
   - **Long press (hold) on back camera:** latches continuous hardware LED torch (`off`/`on` → `torch`; holding again → `off`) with heavy haptic confirmation via Locket's existing `HapticPressable`.
2. **3-State Button Indicator:**
   - **`off`:** translucent dark pill with white flash icon (stock).
   - **`on` (capture flash):** translucent dark pill with yellow flash icon (stock).
   - **`torch` (always-on LED):** solid gold/yellow pill (`#FFB800` / `Colors.YELLOW` on primary overlay, `Colors.GOLD_PRIMARY` on fallback) with a black flash bolt (`#000000`) so latched torch is unmistakable at a glance.
3. **Zero-Flicker Photo & Video Capture:**
   - Drives NitroCamera's native `HybridCameraController.setTorchMode("on")` (`CameraControl.enableTorch(true)`), which stays active seamlessly across live viewfinder preview, photo capture, and video recording.
   - Because `flashMode === "torch"` skips the stock `flashMode === "on"` hardware flash strobe path, taking a photo uses `takeSnapshot` or `takePhoto({ flashMode: "off" })` without flickering or cutting off the lit LED.
4. **Lifecycle Auto-Pause & Deterministic Re-Arm:**
   - Automatically turns the LED off on the post-capture review/caption screen (`POSTCAPTURE`), during upload (`SENDING` / `MEDIA_LOADING`), when switching away from the Camera tab (History/Chat/Settings), and when backgrounding the app.
   - When returning to the live back-camera viewfinder, waits for `HomeCameraView`'s `onPreviewStarted` (`isActive && isPreviewRunning`) before flipping `torchMode` back `"off" → "on"` so CameraX is always active when `enableTorch(true)` executes.
5. **Front-Camera Safety:**
   - Hardware torch only latches on the rear lens (`cameraPosition === "back"` and `device.hasTorch === true`).
   - Holding the flash icon on the front camera is a safe no-op (preventing opaque screen-flash overlays from obscuring the viewfinder), and flipping Back → Front automatically resets `torch` → `off` while leaving normal `on`/`off` capture flash intact.

## Mechanism

- Reuses `Home`'s existing `flashMode` `useState("off")` slot with a third `"torch"` state (zero extra React hooks) and attaches `onToggleFlash.bind(undefined, "torch")` to both the primary viewfinder flash button (`CameraOverlayFlashButton` → `CameraOverlayButton`) and the fallback flash button (`IconButton`), with memo caches expanded to include `onLongPress` and `delayLongPress`.
- Reads runtime toggle and options from `RNFBConfigModule`:
  - Feature guard: `RNFBConfigModule["torchMode"]` (`lp_always_on_torch`).
  - Hold delay: `RNFBConfigModule["delayLongPress"]` (`lp_opt_torch_hold_delay_ms`).
  - Auto-off after capture: `RNFBConfigModule["enableTorch"]` (`lp_opt_torch_auto_off`).

## Options

- **`holdDelayMs`** (`Int`, `200..1000`, default: `350` ms): How long to hold the flash icon before latching always-on torch. In-app presets: `250 ms (Quick)`, `350 ms (Default)`, `500 ms (Standard)`, `750 ms (Long)` (`Restart`).
- **`autoOffAfterCapture`** (`Boolean`, default: `false`): When enabled, resets always-on flash back to `off` after taking a photo or video (`POSTCAPTURE`) instead of automatically re-arming when returning to the live camera (`Restart`).

## Notes

- Enabled by default (`default: true`); runtime toggle and option changes in **Locket Patches Settings → Camera & Media** apply on **Restart**.
