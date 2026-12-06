# Keep deleted Lockets

**Patch name:** `Keep deleted Lockets` · **Default:** `ON` · **In-App Settings:** `Restart` (under **FEED & PRIVACY**)

Keeps Moments that are already cached in History visible after friends delete them, while your own manual `deleteMoment` actions continue working normally.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Hermes HBC v96 (`assets/index.android.bundle`) — structurally locates the History reducer parent (`addDeletedMoments`, `setDeletedMoments`, `deletedMomentsInitTimestamp`) and guards both `deletedMoments` mutator closures behind `RNFBConfigModule["deletedMoments"]`.

## How it works

1. Resolves the History reducer (`addDeletedMoments`, `setDeletedMoments`, `deletedMomentsInitTimestamp`) and its two `deletedMoments` mutator closures (`unsortedMoments`, `filteredAndSorted`, `momentsByFriend`, `splice`) without hardcoded byte offsets.
2. Wraps both mutators with an `RNFBConfig` guard: when **Keep deleted Lockets** is enabled in Locket Patches Settings (and not Master-Paused), server-pushed deletion sets are ignored so cached Moments remain in History.
3. Your own manual deletions go through `deleteMoment` directly and are unaffected.
4. Note: media that was never cached on-device before server-side deletion may no longer load from Firebase Storage.

## Attribution

Concept and History reducer target discovered by [toidicakhia/morphe-app-patches](https://github.com/toidicakhia/morphe-app-patches) (commit `79ee42de`, GPL-3.0); structurally re-engineered with runtime Settings gating for Locket Patches.
