# Locket Gold ring & badge

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Hermes HBC v96 (`assets/index.android.bundle`) + `LocketPatchesRuntime`

## Mechanism

1. **Gold avatar ring (`ForceGoldAvatarRing`):**
   - Structurally locates `AvatarV2`'s `getDynamicStyles` (`OUTER_CIRCLE_SIZE_VARIANTS`, `withBorderInGold`, `DEFAULT_BORDER_COLOR`, `YELLOW`).
   - Inserts a runtime check on `global.nativeModuleProxy.RNFBConfigModule.withBorderInGold` immediately before the `withBorderInGold ? Colors.YELLOW : DEFAULT_BORDER_COLOR` branch while preserving explicit `borderCustomColor` overrides (e.g. custom streak/group rings).
2. **Gold heart badge (`doesUserHaveGoldBadge`):**
   - Wraps `doesUserHaveGoldBadge` via `GuardWithRNFBConfig(..., "gold_badge_enabled", OP_LOAD_CONST_TRUE)` so Locket renders `ic_gold_heart` on avatars and History moments.
3. **In-app Settings toggles:**
   - Exposes two independent switches (**Gold avatar ring** and **Gold heart badge**) inside **Locket Patches** (`Restart` required to apply).
   - Purely client-side visual effect; opt-in (`default: false`).
