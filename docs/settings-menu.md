# Settings menu

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Native Android bottom-sheet `Dialog` extension (`extensions/extension.mpe`) + Hermes HBC v96 (`assets/index.android.bundle`) + Dalvik entry hooks

## Mechanism

1. **In-app Settings row & single-pass bundle flush (`LocketBundleSession` / `SettingsMenuRewriter`):**
   - Enables `betaFeaturesEnabled()` and clones the Support section's `Cell` block in `AccountManagementSheet` to append a **Locket Patches** row with `ic_settings` and `Linking.openURL.bind(Linking, "com.locket.locket://x/extras")`.
   - Acts as the base dependency of all Hermes patches, applying every queued Hermes mutation in a single buffered read/patch/SHA-1/write pass during `finalize`.
2. **Locket-native GUI (`extensions/extension.mpe`):**
   - `MainActivity.onResume` and `MainActivity.onNewIntent` intercept `com.locket.locket://x/extras` before React Native `Linking` processes it, opening `LocketPatchesDialog` (also reachable via the long-press launcher shortcut).
   - Driven declaratively by the `LocketPatchFeature` enum and rendered with `LocketTheme` + `LocketSheetComponents` + `LocketI18n` (`#171717` / `#242326` / `#FFB800`, bundled `ProximaSoft` fonts, `ic_*` drawables, live **`EN / VI`** bilingual language switcher, pinned diacritic-insensitive multi-keyword search bar that indexes both English and Vietnamese labels across all modes, auto-expands matching sub-option trays, and synchronizes card dividers, animated `LocketToggleView`, `LIVE` / `RESTART` / `PATCH-TIME` pills, live master **Viewfinder icons** hide/show toggle for the collapsible `^` viewfinder drawer, **Backup & restore settings** versioned JSON export/import via SAF `LocketResultActivity`, share sheet, or clipboard with `"friendMutes"`, `"vipFriends"`, custom captions, spoofer presets, locked custom launcher icon, and opt-in DM unsent vault inclusion, **Manage cache & storage** (`LocketCacheDialog` / `LocketCacheManager`), async **Export log**, **Clear saved logs**, **Copy debug info**, **Reset to defaults**, and a **Credits** section with `Path`-rendered **GitHub** (`RyuuseiAkira/locket-patches`), **Discord** (`@_4k1ra1310`), `k4z3x0r/kazexor-patches`, and `toidicakhia/morphe-app-patches` links).
3. **Session-wide Native→JS command channel (`LocketJsChannel` & `CommandChannel`) & Lifecycle (`LocketLifecycle`):**
   - Subscribes to `DeviceEventEmitter.addListener("VolumeKeyEvent", ...)` inside `MainNavigator`'s `AppState` `useEffect` (`fn#36103`) and routes structured `{ type, key, value }` command objects inside `MainNavigator`'s handler (`fn#36102`) with direct `navigationRef` access (`"navigate"`, live `"cellular"` state, `"friends"` mute sync, chunked `"moments"` / `"conversations"` snapshots, and `globalThis.commands[type]`), remaining completely disjoint from `useVolumeKeys` (`VolumeZoomAndTimer`).
   - Registers a non-exported translucent `LocketResultActivity` in `AndroidManifest.xml` for SAF document picker/save and API 26–28 device-credential confirmation, hooks `MainActivity.onCreate(Bundle)` to classify plain cold launcher starts, and attaches a single `Application.ActivityLifecycleCallbacks` (`LocketLifecycle`) for pause/resume subsystems.
4. **Cached runtime bridge (`LocketPatchesRuntime` & `LocketPatchesSettings`):**
   - `ReactNativeFirebaseConfigModule.getConstants()` publishes toggle booleans from `LocketPatchFeature`; guarded Hermes functions cache the constants snapshot on `global["RNFBConfigModule"]` on first call so subsequent renders incur zero JNI/TurboModule overhead.
   - Live Dalvik hooks (`Remove share watermarks`, `Screenshot & recording privacy`, `Bypass forced updates`, `Disable tracking & analytics` void/boolean/Promise hooks, `Remove ads` Nimbus init) query `LocketPatchesSettings.isActive(featureId)` directly at runtime; `LocketPatchesEntry.install` also clears `FLAG_SECURE` on `MainActivity.onResume` when `Screenshot & recording privacy` is active.
