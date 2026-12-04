# 🧩 Locket Patches

Morphe patches for **Locket Widget** (`com.locket.Locket`).

## ➕ Add to Morphe

**One tap** (open on the phone that runs Morphe Manager):
[**Add to Morphe**](https://morphe.software/add-source?github=RyuuseiAkira/locket-patches)

**Manually:** Morphe Manager → patch sources **+** → **Remote** → paste
`https://github.com/RyuuseiAkira/locket-patches`

Uninstall the Play Store version of Locket Widget first. The patched build is signed with a different key.
Provide an unmodified APK / APKM (such as `com.locket.Locket` `1.247.3`).

> GPLv3 · Not affiliated with Locket Labs. Targets the Locket Widget versions in the patch list below.
> **Unlock Gold** and **Upload videos from camera roll** depend on `spoofSignaturePatch` (`PackageManager` signature spoofing) so Firebase Auth, Remote Config, and App Check still pass original-certificate checks on re-signed builds.
> Server-enforced entitlements, backend payment receipts, and server-side subscription checks stay controlled by Locket's servers; client-side Gold gates driven by `android_gold_subscription_override` are unlocked locally.

## 🩹 Patches

<!-- PATCHES_START EXPANDED -->
> **[v1.2.0-dev.10](https://github.com/RyuuseiAkira/locket-patches/releases/tag/v1.2.0-dev.10)**&nbsp;&nbsp;&middot;&nbsp;&nbsp;`dev`&nbsp;&nbsp;&middot;&nbsp;&nbsp;**22 patches** across **1 app**&nbsp;&nbsp;&middot;&nbsp;&nbsp;[Full details](PATCHES.md)

| # | App | Patches | Version | Package |
|---|---|---|---|---|
| 1 | [**Locket Widget**](PATCHES.md#locket-widget-comlocketlocket) | 22 | `1.247.3`, `1.247.1` | [`com.locket.Locket`](https://play.google.com/store/apps/details?id=com.locket.Locket) |
<!-- PATCHES_END -->

## ⚙️ In-App Settings Toggles

Open **Locket → Profile / Settings → Locket Patches** (Support section) — or long-press the Locket launcher icon → **Locket Patches** — to control installed patches without repatching. Every row displays its toggle mode, and **Actions** includes **Restart Locket**, **Export log**, **Copy debug info**, and **Reset to defaults**:

| Patch | Default | In-App Settings Toggle | Notes |
|---|---|---|---|
| **Settings menu** | ON | Master **Pause all patches** (`Restart`) | Temporarily restores stock behavior across all toggleable patches |
| **Unlock Gold** | ON | **Toggleable (`Restart`)** | Also preserves custom Gold icon/frame/theme & unlocks Year of the Horse icon |
| **Locket Gold ring & badge** | ON | **Toggleable (`Restart`)** | Separate switches: **Gold avatar ring** (default ON) and self-only **Gold heart badge** (default OFF in Settings; friends stay stock) |
| **Remove share watermarks** | ON | **Toggleable (`Live`)** | Takes effect immediately without restarting |
| **Bypass forced updates** | ON | **Toggleable (`Live`)** | Live-toggles native Play in-app update flow |
| **Disable tracking and analytics** | ON | **Toggleable (`Live`)** | Live-toggles native SDK dispatchers (manifest startup flags stay disabled) |
| **Remove ads** | ON | **Toggleable (`Restart`)** | Toggles History feed ads, ad reporting, eligibility gates, and Nimbus SDK init |
| **Hide upgrade and invite prompts** | ON | **Toggleable (`Restart`)** | Toggles Gold subscribe buttons, discovery popups, upsells, and referral prompts |
| **Faster camera shutter** | ON | **Toggleable (`Restart`)** | Restores fast `takeSnapshot` on Android 14+ (trades HDR/low-light quality) |
| **Ghost mode** | ON | **Toggleable (`Restart`)** | Stops marking viewed History moments as seen (**default OFF in Settings**) |
| **Frosted background blur** | ON | **Toggleable (`Restart`)** | Enables frosted glass blur across 55+ Android screens |
| **Disable haptic feedback** | ON | **Toggleable (`Restart`)** | Turns off vibration feedback across camera, tabs, and buttons (**default OFF in Settings**) |
| **Upload videos from camera roll** | ON | **Patch-time only** | Baked into APK with configurable MiB size option (requires Unlock Gold) |
| **Default back camera** | ON | **Patch-time only** | Baked into APK (shown as status indicator) |
| **Fix reactions in History** | ON | **Patch-time only** | Always-on server bugfix (`from_memory: true`, shown as status indicator) |

## 📚 Documentation

Technical notes, Hermes HBC v96 / DEX patching layout, defaults, and client/server scope live in [`docs/`](docs/):

- [Unlock Gold & Hermes HBC v96 patching](docs/unlock-gold.md) — client-side Gold subscription override, customization preservation & seasonal icon (`default: true`)
- [Locket Gold ring & badge](docs/locket-gold-ring.md) — client-side `#FFB800` Gold avatar ring and self-only Gold heart badge (`default: true`, badge switch OFF by default)
- [Settings menu](docs/settings-menu.md) — Locket-styled bottom sheet inside Support settings to toggle patches (`default: true`)
- [Fix reactions in History](docs/fix-history-reactions.md) — sends `from_memory: true` so History reactions register on the server (`default: true`)
- [Upload videos from camera roll](docs/video-upload.md) — gallery video picker, 512 MiB limit, and Media3 transcode routing (`default: true`)
- [Remove ads](docs/remove-ads.md) — history feed ads, reporting, ad eligibility gates, and Nimbus SDK startup (`default: true`)
- [Bypass forced updates](docs/bypass-forced-updates.md) — force-update dialogs, Play in-app updates, and review prompts (`default: true`)
- [Disable tracking and analytics](docs/disable-tracking.md) — AppsFlyer, Amplitude, Sentry, Firebase Analytics/Performance, and native telemetry (`default: true`)
- [Ghost mode](docs/ghost-mode.md) — prevents marking viewed History moments as seen (`default: true`, toggle OFF by default in Settings)
- [Frosted background blur](docs/background-blur.md) — enables frosted glass blur across Android navigation and sheets (`default: true`)
- [Disable haptic feedback](docs/disable-haptics.md) — disables vibration feedback across camera and UI (`default: true`, toggle OFF by default in Settings)
- [Hide upgrade and invite prompts](docs/hide-upgrade-prompts.md) — Gold banners, discovery popups, settings upsells, and referrals (`default: true`)
- [Remove share watermarks](docs/remove-share-watermarks.md) — strips share overlays while keeping scaling and saving (`default: true`)
- [Default back camera](docs/default-back-camera.md) — starts main camera on the rear lens (`default: true`)
- [Faster camera shutter](docs/faster-camera-shutter.md) — restores fast `takeSnapshot` capture on Android 14+ (`default: true`)

## 🛠️ Building locally

- `./gradlew :patches:buildAndroid` → outputs the patch bundle under `patches/build/libs/patches-*.mpp`
- `./gradlew :patches:test :patches:checkAndroidApi` → runs JVM unit tests and Android API compatibility checks
- Patch your APK/APKM with [Morphe Desktop](https://github.com/MorpheApp/morphe-desktop) or Morphe Manager using that `.mpp` bundle.
- Requires JDK 17+ and GitHub Packages `read:packages` credentials (`gpr.user`/`gpr.key` or `GITHUB_ACTOR`/`GITHUB_TOKEN`) to resolve `app.morphe:*` dependencies.

## 📜 License

[GNU General Public License v3.0](LICENSE).

## 🙏 Credits

- Built with [MorpheApp/morphe-patches-template](https://github.com/MorpheApp/morphe-patches-template), [MorpheApp/morphe-patcher](https://github.com/MorpheApp/morphe-patcher), and [MorpheApp/morphe-patches-library](https://github.com/MorpheApp/morphe-patches-library) (GPLv3).
