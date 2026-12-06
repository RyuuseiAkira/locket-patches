# FlashList fast gallery

**Patch name:** `FlashList fast gallery` · **Default:** `ON` · **In-App Settings:** `Restart` (under **GOLD & APPEARANCE**)

Enables Locket's high-performance FlashList gallery grid recycler for smoother 120Hz scrolling across large History photo archives.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Hermes HBC v96 (`assets/index.android.bundle`: `androidGalleryFlashListEnabled`)

## How it works

1. Guards `androidGalleryFlashListEnabled()` behind `RNFBConfigModule["android_gallery_flash_list_enabled"]` via `HermesMutation.GuardWithRNFBConfig`, returning `true` when active.
2. Switches Locket's History / Gallery grid to FlashList view recycling, reducing layout jank and dropped frames when scrolling through large moment collections.
3. Toggleable under **Locket Patches → GOLD & APPEARANCE** (takes effect on restart).

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
