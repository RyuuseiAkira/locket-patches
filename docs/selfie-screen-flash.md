# Selfie screen-flash boost

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Hermes HBC v96 (`HomeFauxFlash`, `Home` front-camera faux-flash capture triggers) + `LocketScreenFlash` / `LocketLifecycle` / `LocketGridDrawable`

## Mechanism

1. **Customizable Softbox Tone (`HomeFauxFlash`):**
   - Replaces `StyleSheet.create({ fauxFlash: { backgroundColor: WHITE } })` with the resolved RGB hex string published by `LocketPatchesRuntime` on `RNFBConfigModule["fauxFlash"]`:
     - **Pure white:** `#FFFFFF`
     - **Warm softbox:** `#FFF3DC`
     - **Rose tint:** `#FFE6EE`
     - **Golden hour:** `#FFE0B2`
2. **Peak Display Brightness Boost (`LocketScreenFlash`):**
   - Hooks `Home`'s front-camera faux-flash trigger (`capture_with_flash`) to emit `locket:flash:1` when the screen flash activates and `locket:flash:0` once capture completes.
   - Temporarily sets `WindowManager.LayoutParams.screenBrightness = 1.0f` during capture and guarantees an idempotent restore to the prior brightness (typically `BRIGHTNESS_OVERRIDE_NONE`) on `locket:flash:0` (after a 650 ms fade-tail grace aligned with Locket's `withDelay(500, withTiming(0, { duration: 650 }))`), `MainActivity.onPause()`, camera preview `detach`, live toggle OFF, and a hard `2500 ms` watchdog timer.

## Options

- **`defaultTone`** (`white` / `warm` / `rose` / `gold`, default: `white`): Front-camera softbox tint (`Restart` to apply tone changes).
- **`peakBrightness`** (`Boolean`, default: `true`): Temporarily raises display brightness to 100% during front-camera flash (`Live`).

## Notes

- Enabled by default (`default: true`); peak brightness boost toggles **Live** in Settings while tone changes apply on **Restart**.
