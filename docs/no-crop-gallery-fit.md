# No-Crop gallery blur fit & Polaroid

**Patch name:** `No-Crop gallery blur fit & Polaroid` · **Default:** `ON` (defaults **OFF** in Settings) · **In-App Settings:** `Live` (under **CAMERA & MEDIA**)

Keeps full portrait (`9:16` / `3:4`) and landscape (`16:9` / `4:3`) gallery photos uncropped inside a `1:1` square composition over a smooth Gaussian-blurred backdrop or Polaroid / Cinema Matte frame instead of slicing off the top/bottom or sides.

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (`expo-image-manipulator` / Nitro photo pipeline) -> `LocketPhotoProcessor`

## Options

| Option | Key | Default | Description |
|---|---|---|---|
| **Default No-Crop frame style** | `frameStyle` | `blur_fit` | Background frame style for uncropped gallery photos (`blur_fit`, `polaroid_white`, `polaroid_black`, `polaroid_date`, `cinema_matte`) |

## How it works

1. **Square crop interception:**
   - Hooks `expo-image-manipulator`'s square crop pass inside the shared `LocketPhotoProcessor` pipeline whenever **No-Crop gallery blur fit & Polaroid** is enabled in Settings.
2. **1:1 canvas composition:**
   - Fits the entire non-square gallery photo inside a `1:1` square canvas without cropping and renders the selected backdrop style behind it: smooth Gaussian Blur Fit (`blur_fit`), White Polaroid Frame (`polaroid_white`), Black Darkroom Frame (`polaroid_black`), Polaroid + Auto Date (`polaroid_date`), or Cinema Matte Frame (`cinema_matte`).
3. **Live toggle:**
   - Starts **OFF** in **Locket Patches → CAMERA & MEDIA**. Toggle or switch frame styles live at any time without restarting Locket.

## Attribution

Derived from and inspired by [k4z3x0r/kazexor-patches](https://github.com/k4z3x0r/kazexor-patches) (GPL-3.0).
