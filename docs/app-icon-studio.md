# App icon studio (35 icons)

**Patch name:** `App icon studio (35 icons)` · **Default:** `ON` · **In-App Settings:** `Live` (under **GOLD & APPEARANCE**)

Adds a visual 35-icon launcher picker inside Locket Patches Settings — covering Gold, 3D Pastel, Neon, Waves, Flowers, Gems, and Year of the Horse — and prevents Locket's startup script from silently resetting a custom icon back to default.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (`com.locket.Locket.Modules.ChangeIconModule.changeIcon(String)`) -> `LocketAppIconManager` + `LocketAppIconDialog`

## How it works

1. **Visual 35-icon launcher studio (`LocketAppIconDialog`):**
   - Open **Locket Patches → GOLD & APPEARANCE → Open App Icon Studio (35 icons)** to browse and apply any of Locket's 35 built-in `MainActivity*` launcher activity aliases directly via `PackageManager.setComponentEnabledSetting`.
2. **Anti-reset lock (`LocketAppIconManager.shouldBlockStockReset`):**
   - Hooks `ChangeIconModule.changeIcon(String)` before stock icon switching runs.
   - When the user has locked a custom launcher alias in App Icon Studio and the feature is active, blocks Locket's JS `ChangeAppIconSheet` from resetting the icon back to `"Default"` on startup.
3. **Live toggle:** Turning off **App icon studio (35 icons)** or pausing all patches immediately restores stock `ChangeIconModule` behavior.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
