# High refresh rate (120Hz)

**Patch name:** `High refresh rate (120Hz)` · **Default:** `ON` · **In-App Settings:** `Live` (under **GOLD & APPEARANCE**)

Locks Locket's display window to your screen's highest supported refresh rate (or a chosen target cap) to prevent OEM skins such as HyperOS, MIUI, and OneUI from throttling React Native surfaces down to 60 Hz.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (`LocketLifecycle` + `LocketDisplayRefresh.applyTo(Activity)`)

## Options

| Option | Key | Default | Values |
|---|---|---|---|
| **Default target refresh rate** | `refreshMode` | `max` | `max` (Max available), `120` (120 Hz), `90` (90 Hz), `system` (System default) |

Can be toggled and switched live inside **Locket Patches → GOLD & APPEARANCE** without restarting.

## How it works

1. On `Activity` resume (and immediately whenever toggled in Settings via `LocketLifecycle.refreshWindowFlags()`), `LocketDisplayRefresh.applyTo(Activity)` queries the display's supported `Display.Mode` list matching the active physical resolution.
2. Selects the mode matching the requested target (`max`, `120`, `90`, or `system` reset to `0`) and updates `WindowManager.LayoutParams.preferredDisplayModeId` and `preferredRefreshRate`.
3. When disabled, paused, or set to `system`, clears the preference cleanly so Android's system refresh-rate policy takes over.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
