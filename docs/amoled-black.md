# AMOLED Pure Black

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Hermes HBC v96 (`Colors` module initializer) + Dalvik (`classes2.dex`) + `LocketAmoledHelper` / `LocketTheme`

## Mechanism

Guarded behind `RNFBConfigModule["BOTTOM_SHEET_SURFACE"]` (JS) and `LocketPatchesSettings.isActive("amoled_black")` (native):

1. **JS Palette & Chrome Gradient Ramp (`Colors` module):** Injects a runtime-guarded epilogue rewriting the chrome ramp RGB triplet (`'6, 5, 5'` → `'0,0,0'` for `getChromeGradientStops` / `toGradientColors`) and core dark surface tokens (`BACKGROUND`, `BACKGROUND_50`, `MODAL_BACKGROUND`, `BOTTOM_SHEET_BACKGROUND`, `BOTTOM_SHEET_SURFACE`, `NAV_BAR_BACKGROUND`) to true pure black (`#000000` with preserved alpha).
2. **Optional Pitch-Black Cards (`RNFBConfigModule["DARK_GRAY"]`):** When enabled, additionally flattens elevated card/pill tokens (`DARK_GRAY`, `DISABLED`, `JOURNALING_DAY_BG_COLOR`, `WHITE10_ON_TOP_OF_BLACK`) to pure `#000000`.
3. **Native Views & Patch Sheets:** Hooks `ColorFillViewManager.setColor` and `ChromeRampViewManager.setColor` via `LocketAmoledHelper.remapColor(Integer)` (preserving alpha), paints `MainActivity`'s window background `#FF000000` on `onCreate` to avoid startup gray flash, and switches `LocketTheme` sheets and cards to OLED black with subtle hairline borders.

## Options

- **`pitchBlackCards`** (`Boolean`, default: `false`): Also flatten elevated cards, inputs, and calendar cells to `#000000` (restart to apply).

## Notes

- Included in the bundle by default (`default: true`), defaults **OFF** in **Locket Patches** Settings (`Restart` to apply JS palette).
