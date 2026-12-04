# NoThreeFinger

LSPosed module that stops MIUI Home from treating a multi-finger swipe-up as
"go home", per app.

Made for rhythm games: with three or more fingers on screen, MIUI's launcher
would sometimes take the swipe as a home gesture and drop the game to the
desktop. The module swallows that gesture only while an app on your list is in
front; single- and two-finger navigation is untouched.

## Why the usual settings do not work

The gesture is not handled by SystemUI, and it is not controlled by the
`enable_three_gesture` key or by `MiuiMultiFingerGestureManager` (that one
covers three-finger swipe-down, long-press and left/right split). MIUI Home
registers its own input monitor through
`InterceptingGestureInputHelper` and decides there, which is why no system
setting turns it off.

The module hooks `InterceptingGestureInputHelper.onInputEvent`. When the event
has three or more pointers and the foreground app is on the list, the hook
returns without calling `proceed()`, so the event never reaches the launcher's
own handling and the gesture cannot complete.

## Requirements

- MIUI / HyperOS with `com.miui.home` (Xiaomi launcher)
- LSPosed, Zygisk flavour, Xposed API 101
- Module scope: `com.miui.home`

## Install

1. Install the APK from [Releases](../../releases). Builds are signed with a
   project key, so switching from an older debug-signed copy needs one uninstall
   first. Uninstalling does not clear your app list: it lives in the framework
   store, not in the app's own data.
2. Open LSPosed, enable **NoThreeFinger**, and tick the scope `com.miui.home`.
3. Reboot. MIUI Home is a resident process and only picks up the hook on start.
4. Open **NoThreeFinger** and tick the apps that should keep multi-finger input.

Changes apply on the next gesture; no reboot is needed after editing the list.

## Settings

- **Per-app list** — tick apps whose multi-finger swipe-up should be ignored.
- **All apps** — block the gesture everywhere and keep the per-app list for
  later.
- **Status card** — shows whether the settings service is connected. Without
  it the switches stay disabled, because a local copy of the settings would
  never be read by the hook.

The UI uses Material 3 with dynamic colour on Android 12+, a single scrolling
column in portrait, and an overview column beside the list on wide landscape
screens.

## Build

```sh
./gradlew :app:assembleRelease
```

The APK lands in `app/build/outputs/apk/release/`.

Release APKs are signed with a project key. To reproduce that locally, export
`N3F_KEYSTORE`, `N3F_STORE_PASSWORD`, `N3F_KEY_ALIAS` and `N3F_KEY_PASSWORD`
before building; without them the build falls back to the local debug key, and
the resulting APK cannot replace a released one.

Published builds are signed with this certificate:

```
SHA-256 9A:EB:8B:B6:C3:12:F5:29:90:11:7C:32:D5:61:65:E0:27:A1:69:D9:1C:B6:65:AB:C5:C7:5E:B3:24:4B:3D:FE
```

Verify a download with `apksigner verify --print-certs NoThreeFinger-vX.Y.apk`
and compare against the value above. A mismatch means the file did not come
from this repository.

Checks:

```sh
./gradlew :app:lintRelease              # static analysis
./gradlew :app:connectedDebugAndroidTest # settings flow against a fake framework
```

The instrumentation test drives the real `io.github.libxposed:service` library
through a fake framework Binder. It verifies that the UI reads and writes the
framework store rather than its own file, that selections survive activity
recreation, and that a failed write is reported and rolled back.

## Notes and limits

- Foreground app detection uses MIUI Home's `RecentsModel.getRunningTask()`
  because `ActivityManager.getRunningTasks()` returns an empty list for
  non-system callers on Android 14. The package is captured on `ACTION_DOWN`,
  before the launcher takes over the task stack.
- Ties to MIUI internals (`com.miui.home.recents.InterceptingGestureInputHelper`,
  `RecentsModel`). A launcher rewrite may need the hook target updated.
- The hook does not block anything below three fingers, so back gestures,
  home and recents keep working normally.
- Tested on Xiaomi Pad 5 Pro 11" (elish), HyperOS `OS2.0.8.0.UKYCNXM`,
  Android 14, LSPosed on KernelSU.

## Screenshots

| Phone, light | Phone, dark | Tablet landscape |
| --- | --- | --- |
| ![phone light](screenshots/phone-light.png) | ![phone dark](screenshots/phone-dark.png) | ![tablet landscape](screenshots/tablet-landscape.png) |

## Licence

Apache-2.0, see [LICENSE](LICENSE).
