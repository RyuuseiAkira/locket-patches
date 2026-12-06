# Locket Wrapped & activity analytics

**Patch name:** `Locket Wrapped & activity analytics` · **Default:** `ON` · **In-App Settings:** `Live` (under **WIDGETS & SYSTEM**, launcher under **TOOLS**)

Adds a 100% offline Locket Wrapped analytics dashboard inside Locket Patches Settings — including Top 10 Friends leaderboard, longest streak, photo/video ratio, and peak activity hour — with 1-tap `1080×1080` dark-gold PNG share card export.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (`LocketStatsDialog` consuming `LocketBulkSaveManager`'s indexed moment stream and `LocketFriendMuteStore`'s cached friend directory)
- **Dependencies:** `bulkSaveMomentsPatch`, `localFriendMutePatch`

## How it works

1. Reuses the indexed History moment stream captured locally by `LocketBulkSaveManager` and friend names cached by `LocketFriendMuteStore` — zero external API calls or cloud analytics.
2. Open **Locket Patches → TOOLS → Open Locket Wrapped stats** to inspect total moments, Top 10 Friends ranking, photo vs. video breakdown, longest streak, and peak hour.
3. Tap export inside `LocketStatsDialog` to render and save a `1080×1080` dark-gold Locket Wrapped PNG summary card directly to your gallery.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
