# Unlock Catch Up deck

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Hermes HBC v96 (`assets/index.android.bundle`) + `LocketPatchesRuntime`

## Mechanism

Guarded behind `RNFBConfigModule["android_catch_up_enabled"]`:

1. **Swipeable Missed-Moments Deck (`androidCatchUpEnabled`):** Enables Locket's swipeable `CatchUpMomentCard` stack when opening the app from a home-screen widget tap with unseen moments, plus exposes the **Preview Catch Up** row inside `AccountManagement` (`Support` section).
2. **Skeleton Dismiss (`androidCatchUpSkeletonDismissEnabled`):** Allows dismissing the Catch Up loading skeleton card immediately instead of waiting on slow network loads.

## Notes

- Enabled by default (`default: true`), toggleable in **Locket Patches** (`Restart` required).
