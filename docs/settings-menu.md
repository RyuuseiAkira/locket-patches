# Settings menu

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Native Android `Dialog` extension (`extensions/extension.mpe`) + Hermes HBC v96 (`assets/index.android.bundle`) + Dalvik entry hooks

## Mechanism

1. **In-app Settings row (`HermesHbc96`):**
   - Enables `betaFeaturesEnabled()` and clones the Support section's `Cell` block in `AccountManagementSheet` to append a **Locket Patches** row with `ic_settings` and `Linking.openURL.bind(Linking, "com.locket.locket://x/extras")`.
   - Safely repurposes non-overlapping exclusive icon strings in `stringStorage` and adjusts all crossing jumps before relocating `AccountManagementSheet` to EOF.
2. **Native UI & runtime bridge (`extensions/extension.mpe`):**
   - `MainActivity.onResume` and `MainActivity.onNewIntent` intercept `com.locket.locket://x/extras` before React Native `Linking` processes it, opening `LocketPatchesDialog`.
   - `ReactNativeFirebaseConfigModule.getConstants()` publishes toggle states via `LocketPatchesRuntime` so guarded JS getters (`Unlock Gold`, `Faster camera shutter`, `Remove ads`, `Hide upgrade and invite prompts`) read live switch values or fall through to stock code when off or paused.
   - Live Dalvik hooks (`Remove share watermarks`, `Remove ads` Nimbus SDK, `Bypass forced updates` `startUpdate`, and `Disable tracking and analytics` dispatchers) query `LocketPatchesSettings` at runtime.
