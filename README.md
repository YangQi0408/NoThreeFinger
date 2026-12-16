# NoThreeFinger

LSPosed module that stops MIUI's multi-finger gestures while a listed app is in
front: the launcher's swipe-up-to-home and the system framework's multi-finger
gestures.

Made for rhythm games: with three or more fingers on screen, MIUI could take the
gesture and drop the game to the desktop or open a system action. The module
blocks those gestures only while an app on your list is in front; single- and
two-finger navigation is untouched.

## Why the usual settings do not work

MIUI Home registers its own input monitor through
`InterceptingGestureInputHelper` for swipe-up-to-home. The system server's
`MiuiMultiFingerGestureManager` handles three-finger swipe-down, long-press and
left/right gestures. Neither is controlled by a single setting, so the module
hooks both processes.

- `com.miui.home`: `InterceptingGestureInputHelper.onInputEvent` is dropped when
  three or more pointers are down and the foreground app is listed.
- `system` (System Framework, not SystemUI): the private
  `MiuiMultiFingerGestureManager.canPerformGesture(MotionEvent)` is hooked. It
  runs once per gesture on `ACTION_DOWN`; when the manager's focused window
  belongs to a listed app (or the global switch is on), the hook returns
  `false` and the whole gesture is skipped. Missing config, unknown focus and
  reflection errors let the original method proceed.

The hook keeps the global input monitor and system settings untouched; it only
changes the return value of that one decision method.

## Requirements

- MIUI / HyperOS with `com.miui.home` (Xiaomi launcher)
- LSPosed, Zygisk flavour, Xposed API 101
- Module scope: `com.miui.home` and `system` (system framework)

## Install

1. Install the APK from [Releases](../../releases). Builds are signed with a
   project key, so switching from an older debug-signed copy needs one uninstall
   first. Record your selections before uninstalling: framework retention
   is not guaranteed. A signed v1.1 installation can be updated in place.
2. Open LSPosed, enable **NoThreeFinger**, and tick both scopes: `com.miui.home`
   and `system` (system framework).
3. Reboot. MIUI Home and system_server are resident processes and only pick up the
   hooks on start.
4. Open **NoThreeFinger** and tick the apps that should keep multi-finger input.

Changes apply on the next gesture; no reboot is needed after editing the list.
Enabling or disabling a scope still requires a reboot.

NoThreeFinger never writes `enable_three_gesture`. If you disabled this setting
for testing, restore its previous value manually after enabling both scopes.
Disable any separate script that toggles it before testing. With “All apps” off,
check that split screen still works outside the list. To revert to launcher-only
protection, remove System Framework from the scope and reboot.

## Settings

- **Per-app list** — tick apps whose multi-finger swipe-up should be ignored.
- **All apps** — block the gesture everywhere and keep the per-app list for
  later.
- **Status card** — shows whether the settings service is connected. Being
  online only means the configuration store is reachable; it does not prove
  that the hooks are active in `com.miui.home` or `system`. Without the service
  the switches stay disabled, because a local copy of the settings would never
  be read by the hook.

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
recreation, and that a failed write is reported and rolled back. A second test
covers the shared rule decision and the focused-window reader without needing
the libxposed runtime.

## Notes and limits

- In `com.miui.home`, foreground app detection uses MIUI Home's
  `RecentsModel.getRunningTask()` because `ActivityManager.getRunningTasks()`
  returns an empty list for non-system callers on Android 14. The package is
  captured on `ACTION_DOWN`, before the launcher takes over the task stack.
- In `system`, the focused app comes from the manager's own
  `mCurrentFocusedWindow` field and `getOwningPackage()`, cached once at
  system-server start; no ActivityManager or Binder task query is made.
- Ties to MIUI internals (`com.miui.home.recents.InterceptingGestureInputHelper`,
  `RecentsModel`, `MiuiMultiFingerGestureManager` and its private
  `canPerformGesture` / `mCurrentFocusedWindow`). A MIUI rewrite may need the
  hook target updated.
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
