# VIP friends incoming auto-save

**Patch name:** `VIP friends incoming auto-save` · **Default:** `ON` (defaults **OFF** in Settings) · **In-App Settings:** `Live` (under **FEED & PRIVACY**)

Star chosen VIP friends in Locket Patches Settings to automatically archive their incoming photos and videos in full resolution to `DCIM/Locket/VIP` with persistent deduplication.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (`LocketVipStore` + `LocketVipDialog`, triggered from `LocketBridgeDispatcher` / `LocketBulkSaveManager` moment snapshots)
- **Dependencies:** `bulkSaveMomentsPatch`, `localFriendMutePatch`

## Options

| Option | Key | Default | Description |
|---|---|---|---|
| **Save into DCIM/Locket/VIP subfolder** | `vipSubfolder` | `true` | Keeps VIP friends' auto-saved moments in a dedicated `DCIM/Locket/VIP` album folder |

## How it works

1. Open **Locket Patches → FEED & PRIVACY → Manage VIP auto-save friends** to star or unstar specific friends from your local friend directory (`LocketVipDialog`).
2. Whenever incoming Moments are indexed through the JS-to-native moment stream, `LocketVipStore` checks whether the sender is starred and downloads full-resolution photos and `.mp4` videos on a background thread.
3. Maintains a persistent deduplication ledger so each moment is saved only once. Starts **OFF** in Settings until you enable it.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
