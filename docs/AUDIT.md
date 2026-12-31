# Source audit (upstream d81c987, 14 Java files, ~2300 lines)

Read in full before any build. Findings:

- **No CEC code.** The app never talks CEC. It listens to Android's own `VOLUME_CHANGED_ACTION` and
  `STREAM_MUTE_CHANGED_ACTION` for `STREAM_MUSIC` and reads `AudioManager.getStreamVolume`. The number
  is the soundbar's level only when the TV runs ARC "full volume" mode and writes the soundbar's
  `<Report Audio Status>` into that stream. On the B750 this is **unverified** (the real check).
- The overlay shows the current stream value. While a key is held it counts one step per repeat, then settles on the reported level.
- **Upstream had no INTERNET permission, no network code, no `exec`/`Runtime`.** Only reflection:
  `SystemProperties.get` for TCL Guard flags (`SystemScreens`).
- Permissions upstream: FOREGROUND_SERVICE(_SPECIAL_USE), SYSTEM_ALERT_WINDOW, RECEIVE_BOOT_COMPLETED.
  `BootReceiver` and the service/receivers are not abusable from other apps with data (extras are
  only a "reason" string for the log; `VolumeService` is not exported).
- Build: `build.sh`, no Gradle, builds fine with JDK 21 + build-tools 34.0.0 (no 17 needed).

# Changes in this fork
- Added a TV-side "Soundbar Control" panel (ControlActivity, fixed ControlTable, pluggable Transport:
  CecTransport = volume/mute via AudioManager; IrHaTransport = unimplemented stub, supports nothing;
  other rows show NOT SUPPORTED over CEC). Overlay code untouched.
- `scripts/privacy-scan.sh`.
- `HaWebhook` posts the settled level (numbers and booleans only) to one fixed address. The address and the INTERNET permission
  are added by `build.sh` only when an address is configured.

# What emulator tests do NOT prove
The emulator's AudioService stands in for the TV's CEC audio-status path. Whether the TCL C8L passes
volume keys over CEC to the HW-B750 and whether the B750 reports its level is only provable on the real TV.
