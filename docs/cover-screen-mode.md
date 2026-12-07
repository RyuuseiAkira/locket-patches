# Cover screen & Z Flip layout

**Patch name:** `Cover screen & Z Flip layout` · **Default:** `ON` · **In-App Settings:** `Restart` (under **APPEARANCE**)

Adapts Locket's Home camera, Post-Capture, and History layouts for compact square cover screens such as Samsung Galaxy Z Flip 5/6/7 Flex Windows and Motorola Razr external displays, with reactive fold/unfold transitions and zero regressions when unfolded.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.2`, `1.247.1`
- **Runtime:** Hermes HBC v96 (28 relocated sites, 0 bytes modified in `Home`: `useDimensions` module init & hook, `Home` `styles` getters and 5 style `useMemo` closures, `HomeBottomSection`, `HistoryCell` 3 style `useMemo` closures, `CAPTURE_BUTTON_WIDTH_RATIO` & `CAPTURE_BUTTON_BORDER_RATIO` getters, `NAV_BAR_RESERVED_HEIGHT` getter, `FloatingNavBar`, `FloatingNavBarAccessories`, `QrCodeDiscoveryTooltip`, `FloatingHeader`, `HomeTabHeader`, `HeaderCenterButton`, `FriendsSheetButton`, `SendReaction`, `HistoryScreen`) + `AndroidManifest.xml` (`MainActivity` `configChanges` `density|fontScale`) + Dalvik (`LocketPatchFeature`, `LocketPatchOption`, `LocketPatchesSettings`, `LocketGridDrawable`)

## Options

| Option | Key | Default | Values | Description |
|---|---|---|---|---|
| **Cover screen activation** | `coverScreenMode` | `auto` | `auto`, `always`, `off` | `auto` activates on compact/square screens (`aspectRatio < 1.35` or `height < 560 dp`) and returns 100% stock metrics when unfolded. `always` forces compact cover layout on any screen. `off` keeps stock layout. |
| **Cover screen layout** | `coverScreenLayout` | `split` | `split`, `vertical` | `split` (**Split Studio**) places the `1:1` viewfinder on the left and a vertical thumb rail (Gallery, Shutter, Flip / Cancel, Send, Captions) on the right clear of the Z Flip 5/6 bottom-right camera cutout. `vertical` (**Compact Vertical**) centers a scaled `1:1` viewfinder above a compact horizontal control row. |
| **Cover screen nav bar** | `coverScreenNavBar` | `hidden` | `hidden`, `compact`, `stock` | `hidden` (**Auto-hide**) hides `FloatingNavBar` on cover screens (`6 dp` reserved; swipe horizontally for Grid/Chat and vertically for History). `compact` renders a `0.86×` compact pill (`50 dp` reserved). `stock` keeps the full nav bar (`78 dp` reserved) while sizing the viewfinder cleanly above it. |

All options can be customized inside **Akira Patches → APPEARANCE** without repatching.

## Layouts & Spatial Budget

| Device / Screen | Viewport (dp) | Layout + Nav | Header | Viewfinder (`1:1`) | Shutter | Bottom Strip | Nav Reserved | Overflow |
|---|---:|---|---:|---:|---:|---:|---:|---:|
| **Z Flip 5/6 Cover** (`720×748 @ 320 dpi`) | `360 × 374` | `split` + `hidden` | `38 dp` | `248 × 248 dp` | `57 dp` | `48 dp` | `6 dp` | `0 dp` |
| **Z Flip 5/6 Cover** (`720×748 @ 320 dpi`) | `360 × 374` | `vertical` + `hidden` | `38 dp` | `190 × 190 dp` | `52 dp` | `46 dp` | `6 dp` | `0 dp` |
| **Z Flip 5/6 Cover** (`720×748 @ 320 dpi`) | `360 × 374` | `split` + `compact` | `38 dp` | `196 × 196 dp` | `56 dp` | `48 dp` | `50 dp` | `0 dp` |
| **Z Flip 7 Cover** (`948×1048 @ 360 dpi`) | `421 × 466` | `split` + `hidden` | `38 dp` | `314 × 314 dp` | `62 dp` | `72 dp` | `6 dp` | `0 dp` |
| **Moto Razr Cover** | `412 × 412` | `split` + `hidden` | `38 dp` | `286 × 286 dp` | `62 dp` | `48 dp` | `6 dp` | `0 dp` |
| **Unfolded / Tall Phone** (`1080×2400`) | `411 × 914` | `auto` (inactive) | `72 dp` (stock) | `411 × 411 dp` (stock) | stock | stock | `78 dp` (stock) | `0 dp` |

## How it works

1. **Live fold/unfold dimensions (`useDimensions` + `AndroidManifest.xml`):** Stock Locket reads `Dimensions.get('screen')` once at JS module startup and omits `density|fontScale` from `MainActivity`'s `android:configChanges`, causing cover screens to overflow and DPI-changing fold/unfold transitions to recreate the Activity. The patch appends `density|fontScale` to `MainActivity`'s `android:configChanges`, wires `react-native`'s `useWindowDimensions()` into `useDimensions()`, computes height-aware cover-screen metrics when active, and publishes a snapshot to `globalThis.layoutState` while preserving 100% stock math whenever unfolded.
2. **Split Studio & Compact Vertical without touching `Home`:** `Home` sits near Hermes's compact register-frame limit (`frameSize = 125 / 127`), so this patch modifies **0 bytes** in `Home` itself. Instead, it updates `Home`'s `styles` getters (`dotsContainer` positioned cleanly below `"Add a message"` and `bottom` reserving `76 + navReserved` unscaled height at `0.72×` on compact strips so `HomeFriendsList` never clips across `hidden`, `compact`, or `stock` nav bar modes while clearing Android 15's gesture bar via `effBottom = min(bottom, 14)`), hides the pre-capture `History v` indicator in `HomeBottomSection` and the `"Share your code!"` `QrCodeDiscoveryTooltip` post-hooks on cover screens, and updates 5 tiny style `useMemo` closures (`container`, `header`, `image`, `mainButtons`, `mainButton`) plus `CAPTURE_BUTTON_WIDTH_RATIO` and `CAPTURE_BUTTON_BORDER_RATIO` (`~3.6 dp` gold shutter ring) so Gallery / Shutter / Flip and Post-Capture `DRAFT` / `Cancel` / `Send` / `Captions` / `HomeFriendsList` fit cleanly with `>= 48 dp` touch targets and proportional corner radii.
3. **Hook-safe `FloatingNavBar`, `FloatingHeader` & History feed sizing:** Adjusts `NAV_BAR_RESERVED_HEIGHT` dynamically (`6 dp` / `50 dp` / `78 dp`), evaluates `hidden` / `compact` (`0.86×`) presentation after all React hooks in `FloatingNavBar` and `FloatingNavBarAccessories` have executed so live fold ↔ unfold transitions never violate React's Rules of Hooks, scales `FloatingHeader` (`0.85×`) / `HomeTabHeader` / `HeaderCenterButton` / `FriendsSheetButton` cleanly inside the `38 dp` header slot without `"7 Frien..."` truncation, and adjusts `HistoryCell`, `SendReaction`, and `HistoryScreen` so History photos, author metadata, and `MomentReplyBar` never overlap or truncate on cover screens.
4. **Native viewfinder drawer scaling:** Scales `LocketGridDrawable`'s collapsible `^` viewfinder drawer and offsets cleanly on compact `180–260 dp` viewfinders so it never collides with Locket's Zoom pill while keeping normal tall viewfinders unchanged.

## Attribution

Requested in [toidicakhia/morphe-app-patches#71](https://github.com/toidicakhia/morphe-app-patches/issues/71).
