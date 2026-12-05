# Video autoplay & data saver

**Patch name:** `Video autoplay & data saver` · **Default:** `ON` · **In-App Settings:** `Restart` (under **CAMERA & MEDIA**)

Controls when video moments download and play automatically (**Always**, **Wi-Fi / unmetered only**, or **Tap to play**), blocks background `.mp4` cellular prefetching until you tap a video, and optionally starts video moments muted with 1-tap audio toggle.

## How it works

1. **Centralized `VideoMoment` & prefetch gating (`fn#33298`, `_cacheVideoAsync` `fn#33304`, and `useCatchUpPrefetch` `fn#50729`):**
   - All 5 video surfaces in Locket (`HistoryCell`, `PagerPage`, `CatchUpMomentCard`, `MomentThumbnail` grid, and `ReplyMomentMessage`) render through `VideoMoment` (`fn#33298`).
   - Computes `canDownload = Boolean(isLocalMoment || autoAllowed || manualPlay)` and gates **both** imperative playback (`effectiveShouldPlay` in `env[2]`) **and** `.mp4` network caching inside `_cacheVideoAsync` (`fn#33304`) plus Catch Up stack video prefetching (`useCatchUpPrefetch` `fn#50729`, while keeping `FastImage.preload` thumbnails intact). On cellular under `Wi-Fi / unmetered only` or in `Tap to play (Off)`, zero `.mp4` bytes are downloaded until you tap the card.
2. **Live metered network tracking (`LocketNetworkMonitor` + `CommandChannel` `"cellular"`):**
   - Publishes initial metered/cellular state on `RNFBConfigModule["cellular"]` at startup and registers a lightweight `ConnectivityManager.NetworkCallback` on `LocketLifecycle.onActivityResumed` that pushes live Wi-Fi ↔ cellular changes to `globalThis.cellular`.
3. **Start muted & passive tap-to-play / tap-to-unmute (`fn#33297` & `fn#33312`):**
   - Wires `<Video muted={mutedState}>` (`VOLUME_MUTED` initial default) and attaches passive `onTouchStart` / `onTouchEnd` handlers (`<= 14 px` slop, `<= 400 ms` duration) on full-screen `VideoMoment` cards: tapping a paused video starts download & playback (`setManualPlay(true)`), and tapping a playing video toggles mute/unmute without interfering with pager swipes or History grid cell taps.

## Options

| Option | Type | Default | Apply | Description |
| :--- | :--- | :--- | :--- | :--- |
| `autoplayMode` / **Video autoplay** | `Choice` | `Always autoplay (Stock)` | Restart | `Always autoplay (Stock)`, `Wi-Fi / unmetered only`, or `Tap to play (Off)` |
| `startMuted` / **Start videos muted** | `Boolean` | `false` | Restart | Starts video moments muted until you tap the video to toggle audio |
