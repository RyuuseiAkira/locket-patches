# Widget refresh control

## Target

- **App:** Locket Widget (`com.locket.Locket`)
- **Confirmed versions:** `1.247.3`, `1.247.1`
- **Runtime:** Dalvik (`classes2.dex`) + `LocketWidgetController`

## Mechanism

Guarded live behind `LocketPatchesSettings.isActive("widget_control")`:

1. **Scheduler Routing (`android_widget_workmanager_enabled`):** Dynamically hooks Locket's native WorkManager gate so intervals `< 15 min` use AlarmManager and intervals `>= 15 min` use WorkManager.
2. **Custom Intervals & Mutual Cancellation:** Hooks both Locket's AlarmManager scheduler (`480000` ms stock) and WorkManager periodic scheduler (`15` min stock) to apply the chosen interval and cancel the opposing scheduler whenever switching modes so duplicate background wakeups never run.
3. **Manual-Only Mode (`0 min`):** Cancels both periodic AlarmManager alarms and `widget_refresh_periodic` WorkManager jobs while leaving push-driven widget updates intact.
4. **Live Rescheduling:** Changing the interval or toggling the feature in **Locket Patches** Settings reschedules immediately via patch-time fingerprinted reflection names.

## Options

- **`refreshIntervalMinutes`** (`Int`, default: `15`, range `0–720`): `0` = Manual only, `1–14` = AlarmManager (Android Doze may defer alarms), `15–720` = WorkManager (live customizable in Settings).

## Notes

- Enabled by default (`default: true`), toggleable in **Locket Patches** (`Live` — reschedules immediately).
