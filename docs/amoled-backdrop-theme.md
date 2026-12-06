# AMOLED black & custom backdrop theme

**Patch name:** `AMOLED black & custom backdrop theme` · **Default:** `ON` (defaults **OFF** in Settings) · **In-App Settings:** `Live` (under **GOLD & APPEARANCE**)

Overrides Locket's dynamic feed and History backdrop colors live to Pure AMOLED Black (`#000000`) or 6 curated dark palettes with zero restart.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (`BackdropColorModule.getBackdropColor`, `ChromeRampViewManager.setColor`, `ColorFillViewManager.setColor`) -> `LocketBackdropTheme`

## Options

| Option | Key | Default | Description |
|---|---|---|---|
| **Default backdrop theme** | `backdropThemePreset` | `amoled_black` | Fixed dark surface palette (`amoled_black`, `midnight_navy`, `obsidian_gray`, `rose_noir`, `emerald_night`, `warm_espresso`, `royal_indigo`) |

## How it works

1. **Backdrop resolution short-circuit:** Intercepts `BackdropColorModule.getBackdropColor(String, Promise)` and immediately resolves the React Native `Promise` with the selected palette hex via `LocketBackdropTheme.tryResolveOverrideBackdrop`, skipping Glide thumbnail decoding when active.
2. **Native ramp & fill override:** Hooks `ChromeRampViewManager.setColor` and `ColorFillViewManager.setColor` through `LocketBackdropTheme.overrideColorInt(Integer)` to replace the RGB channels with the selected dark theme while preserving the view's original alpha channel.
3. **Live switching:** Starts **OFF** in **Locket Patches → GOLD & APPEARANCE**. Enabling it or changing the preset applies immediately without restarting Locket.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
