# Vietnamese viral caption pack

**Patch name:** `Vietnamese viral caption pack` · **Default:** `ON` · **In-App Settings:** `Restart` (under **CAMERA & MEDIA**)

Adds a dedicated `🇻🇳 Trend VN` section with 12 Vietnamese Gen Z gradient caption cards (`Slay quá trời`, `Cà phê chill`, `Trà sữa thôi`, `Đi ăn thui`, `Leo rank nè`, `Đêm khuya rồi`, `Đang trên đường`, `Xinh xỉu lun`, `Đi ngủ thui`, `Cháy phố`, `Chill nhạc`, `Nhớ người ấy`) plus an in-app **Custom Captions Studio** for creating, editing, and reordering your own gradient caption cards.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Hermes HBC v96 (`InjectVietnameseCaptionPresets`, guarded by `overlay_items`) + Dalvik (`LocketCaptionPresets`, `LocketCustomCaptionsDialog`, `LocketPatchesRuntime`)

## Options

| Option | Key | Default | Description |
|---|---|---|---|
| **Custom gradient captions (optional)** | `customPresets` | `""` | Semicolon-separated custom cards using `emoji\|Text\|#fromHex\|#toHex` (e.g. `🚀\|Bay cao\|#0F2027\|#2C5364;🧋\|Trà đào`). Leave blank for the default Trend VN pack. |

## How it works

1. **Dynamic Hermes caption injection (`InjectVietnameseCaptionPresets`):**
   - Rewrites Locket's caption overlay item loader structurally (zero raw hex patterns) to read dynamic gradient preset JSON published by `LocketPatchesRuntime` when **Vietnamese viral caption pack** (`overlay_items`) is active.
   - Coexists cleanly with **Unlock all caption overlays** (`android_overlay_items_enabled`) so stock seasonal/decorative overlays and Trend VN / custom gradient cards appear together.
2. **Safe JSON serialization (`LocketCaptionPresets`):**
   - Sanitizes custom specs (escaping control characters `< 0x20`, validating `#RRGGBB` hex colors, enforcing caps of 16 custom cards / 48-char labels / 12-code-unit icons) before generating the overlay JSON payload.
3. **In-app Custom Captions Studio (`LocketCustomCaptionsDialog`):**
   - Open **Locket Patches → CAMERA & MEDIA → Manage custom caption presets** to add, edit, reorder, or delete custom gradient cards live with instant preview swatches, backed up automatically by **Backup & restore**.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
