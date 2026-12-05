# Bulk save moments

**Patch name:** `Bulk save moments` · **Default:** `ON` · **In-App Settings:** `Live` (under **CAMERA & MEDIA**)

Batch-downloads photos and videos from your loaded History feed in full resolution to `DCIM/Locket`, preserving original capture timestamps and tracking previously saved moments so repeat runs skip duplicates automatically.

## How it works

1. **Chunked moment index (`HistoryProvider` `fn#38679` + `CommandChannel` `fn#36102`):**
   - Exposes `HistoryProvider`'s unfiltered `moments` map (`Record<canonical_uid, Moment>`) and `authUserId` to the `CommandChannel` `"moments"` handler, which streams chunks of `80` moment descriptors over `"locket:moments:"` when you open the downloader.
   - Because `HistoryProvider`'s raw `moments` map sits upstream of `isVisibleInHistory`, moments from locally feed-muted friends remain available if you explicitly select them.
2. **Bounded native downloader (`LocketBulkSaveManager` + `LocketBulkSaveDialog`):**
   - Filters moments by scope (**All moments**, **My moments only**, **Friends only**, or **Specific friend**) and downloads full-resolution `.mp4` videos (`video_url`) or photos (`thumbnail_url` / CDN URL) on a bounded 2-thread background executor with live progress and instant **Cancel** cleanup (`cancelCurrentJob()`).
   - Writes to `DCIM/Locket` via `MediaStore` (`IS_PENDING = 1 -> 0` and `DATE_TAKEN` / `DATE_MODIFIED` set to the moment's original timestamp) on Android 10+ (API 29+), or `Environment.getExternalStoragePublicDirectory(DIRECTORY_DCIM)/Locket` + `MediaScannerConnection.scanFile` on Android 8.0–9 (API 26–28).
   - Records saved `canonical_uid`s in `files/locket_patches_saved_moments.txt` when **Skip already-saved moments** is enabled.

## Controls & Scope Notes

- **Open bulk moment downloader** (in **Locket Patches → CAMERA & MEDIA**): Choose scope, optional friend, and duplicate-skip behavior, then monitor progress or cancel cleanly at any time.
- **Loaded History scope:** Exports moments currently present in `HistoryProvider`'s local cache/memory map. To include older moments that have not been paged from Locket's servers yet, scroll back through History first before opening the downloader.
