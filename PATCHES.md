# Patches

> Generated from `patches-list.json` — **v1.2.0-dev.1** (`dev`) · **11 patches** across **1 app** · back to [README](README.md)

---

## Locket Widget (com.locket.Locket)

**Supported versions:** `1.247.3` `1.247.1`

| Patch | Details |
|---|---|
| **Bypass forced updates** | Prevents forced update dialogs, Google Play in-app update flows, and automatic review prompts. |
| **Default back camera** | Starts the main camera on the back lens instead of the front selfie camera. |
| **Disable tracking and analytics** | Disables AppsFlyer, Amplitude, Sentry crash/tracing, Firebase Analytics/Performance, and native telemetry. |
| **Faster camera shutter** | Uses fast preview snapshots on Android 14+ (API 34+) instead of full-capture takePhoto. Trades HDR/low-light quality for shutter speed. |
| **Fix reactions in History** | Includes from_memory: true in History reaction requests so reactions register on the server. |
| **Hide upgrade and invite prompts** | Hides Gold subscription banners, feature discovery popups, settings upsells, and rewarded referral prompts. |
| **Remove ads** | Disables history feed ads, ad reporting, client-side ad eligibility gates, and Nimbus ad SDK startup. |
| **Remove share watermarks** | Strips Locket overlay watermarks from shared History and Moment images while preserving normal saving and scaling. |
| **Settings menu** | Adds an in-app Locket Patches settings menu inside Locket's Settings screen to toggle patches. |
| **Unlock Gold** | Unlocks client-side Locket Gold features by overriding the remote config subscription check. |
| **Upload videos from camera roll** | Allows selecting and uploading videos from the device gallery alongside photos. |

---
