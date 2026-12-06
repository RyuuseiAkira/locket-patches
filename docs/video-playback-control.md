# Video autoplay & data saver

**Patch name:** `Video autoplay & data saver` · **Default:** `ON` · **In-App Settings:** `Restart` (under **CAMERA & MEDIA**)

Controls when video moments download and play automatically (**Always**, **Wi-Fi / unmetered only**, or **Tap to play**), blocks background `.mp4` cellular prefetching until you tap a video, adds 1-tap play/pause toggling on full-screen cards, and displays a frosted bottom-right play indicator badge whenever a video is paused.

## How it works

1. **Centralized `VideoMoment` & prefetch gating (`fn#33298`, `_cacheVideoAsync` `fn#33304`, and `useCatchUpPrefetch` `fn#50729`):**
   - All 5 video surfaces in Locket (`HistoryCell`, `PagerPage`, `CatchUpMomentCard`, `MomentThumbnail` grid, and `ReplyMomentMessage`) render through `VideoMoment` (`fn#33298`).
   - Tracks a per-card `playOverride` state (`null` = follow autoplay policy, `true` = user tapped play, `false` = user tapped pause; resets to `null` on scroll-away), computes `canDownload = Boolean(isLocalMoment || autoAllowed || playOverride === true)`, and gates **both** playback (`effectiveShouldPlay` in `env[2]` + declarative `<Video paused={!effectiveShouldPlay}>`, preserving stock `muted: true`) **and** `.mp4` network caching inside `_cacheVideoAsync` (`fn#33304`) plus Catch Up stack video prefetching (`useCatchUpPrefetch` `fn#50729`, while keeping `FastImage.preload` thumbnails intact). On cellular under `Wi-Fi / unmetered only` or in `Tap to play (Off)`, zero `.mp4` bytes are downloaded until you tap the card.
2. **Live metered network tracking (`LocketNetworkMonitor` + `CommandChannel` `"cellular"`):**
   - Publishes initial metered/cellular state on `RNFBConfigModule["cellular"]` at startup and registers a lightweight `ConnectivityManager.NetworkCallback` on `LocketLifecycle.onActivityResumed` that pushes live Wi-Fi ↔ cellular changes to `globalThis.cellular`.
3. **Tap-to-play/pause & bottom-right paused badge (`fn#33297` & `fn#33312`):**
   - Attaches passive `onTouchStart` / `onTouchEnd` handlers (`<= 14 px` slop, `<= 400 ms` duration) on full-size `VideoMoment` cards (`resolvedSize >= 200 dp`, covering History, Catch Up, Pager, and chat replies while leaving 3-column History grid thumbnails untouched): tapping toggles play ↔ pause cleanly without interfering with pager swipes or grid cell taps.
   - Renders a non-interactive (`pointerEvents="none"`) frosted circular `36×36 dp` play badge (`▶`) in the bottom-right corner (`right: 20, bottom: 20`, clearing Locket's rounded card corners) whenever a full-size video card is paused, hiding automatically during playback.

## Options

| Option | Type | Default | Apply | Description |
| :--- | :--- | :--- | :--- | :--- |
| `autoplayMode` / **Video autoplay** | `Choice` | `Always autoplay (Stock)` | Restart | `Always autoplay (Stock)`, `Wi-Fi / unmetered only`, or `Tap to play (Off)` |
