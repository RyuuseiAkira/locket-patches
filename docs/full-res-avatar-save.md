# Full-res avatar viewer & save

**Patch name:** `Full-res avatar viewer & save` · **Default:** `ON` · **In-App Settings:** `Live` (under **FEED & PRIVACY**)

Long-press any user's profile avatar in chats, conversation headers, friend lists, or History to preview it in full resolution and save it to `Pictures/Locket`.

## How it works

1. **Universal avatar hook (`AvatarV2InnerCircle`):** Wraps the `profile_picture_url` `FastImage` element in `<Pressable onLongPress={VolumeKeyModule.addListener.bind(mod, "locket:avatar:" + url)}>` with no `onPress` prop so all existing short-tap actions bubble through untouched.
2. **Native preview modal (`LocketAvatarDialog`):** `LocketBridgeDispatcher` checks `LocketPatchesSettings.isActive("full_res_avatar_save")` live, validates the `https://` URL, fetches the full-resolution image off the main thread, displays dimensions & size, and offers one-tap **Save to Gallery** (`MediaStore.Images.Media` → `Pictures/Locket`) and **Copy URL**.
