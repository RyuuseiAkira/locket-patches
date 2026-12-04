# Settings menu

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Native Android bottom-sheet `Dialog` extension (`extensions/extension.mpe`) + Hermes HBC v96 (`assets/index.android.bundle`) + Dalvik entry hooks

## Mechanism

1. **In-app Settings row (`HermesHbc96`):**
   - Enables `betaFeaturesEnabled()` and clones the Support section's `Cell` block in `AccountManagementSheet` to append a **Locket Patches** row with `ic_settings` and `Linking.openURL.bind(Linking, "com.locket.locket://x/extras")`.
   - Safely repurposes non-overlapping exclusive icon strings in `stringStorage` and adjusts all crossing jumps before relocating `AccountManagementSheet` to EOF.
2. **Locket-native GUI (`extensions/extension.mpe`):**
   - `MainActivity.onResume` and `MainActivity.onNewIntent` intercept `com.locket.locket://x/extras` before React Native `Linking` processes it, opening `LocketPatchesDialog`.
   - Matches Locket's native `AccountManagementSheet` aesthetic: `#171717` rounded bottom sheet with top grabber pill, `#242326` grouped cards, `#FFB800` / `#FFE399` Locket gold accents, Locket's bundled `ProximaSoft` fonts, bundled `ic_*` vector icons, custom animated `LocketToggleView` switches, and inline `LIVE` / `RESTART` / `PATCH-TIME` mode pills.
3. **Runtime bridge (`LocketPatchesRuntime` & `LocketPatchesSettings`):**
   - `ReactNativeFirebaseConfigModule.getConstants()` publishes toggle booleans read synchronously by guarded Hermes functions (`global.nativeModuleProxy.RNFBConfigModule`), falling through verbatim to stock bytecode when switched off or when **Pause all patches** is active.
   - Live Dalvik hooks (`Remove share watermarks`, `Bypass forced updates`, `Disable tracking & analytics`, `Remove ads` Nimbus init) query `LocketPatchesSettings` directly at runtime.
