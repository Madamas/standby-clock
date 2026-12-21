# Foldable support — baseline and physical QA

The legacy acceleration thresholds are intentionally unchanged. No hinge-based
background launch is implemented/enabled until hardware measurements are available.
WindowManager is activity-scoped; absence of a FoldingFeature is not proof of a closed device.
For a separating fold, show the existing pager in the upper (tabletop) or larger
side (book) pane; leave the remainder black. The existing two-stack landscape
layout remains, with vertically arranged stacks in tall windows. This is a
conservative first layout, not a final dual-pane Flex design.

## Build and install
```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
adb devices
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
Use a disposable test device/profile or a correctly signed build; don't uninstall
the production app just to resolve a signing mismatch. The qa variant is available
for side-by-side testing; diagnostics below are debug-only.

## Capture measurements
```sh
adb shell dumpsys sensorservice > sensors.txt
adb shell dumpsys display > display.txt
adb shell dumpsys device_state > device-state.txt
adb shell dumpsys activity activities > activities.txt
adb shell dumpsys power > power.txt
adb logcat -v threadtime -s StandByPosture StandByService ActivityTaskManager > posture.log
```
Do not share unrelated app/task or notification details from dumpsys/logcat.
Log posture changes, display rotation, sampled acceleration, hinge sensor if
present, eligibility and Activity lifecycle. Hold each pose for at least 10s:
closed upright/sideways/flat; opened flat/upright/sideways; tabletop and book at
roughly 75/90/105/120/150 degrees. Record charging and screen state separately.
Check wake-up accelerometer availability; measure rather than infer sensor axes.

## Fold7 acceptance
- Open manually on cover and inner screen: check all three pages, both stacks,
  long-press editor, cutouts, narrow and zoomed windows.
- Enter tabletop/book; verify content doesn't cross fold, app doesn't finish or
  turn screen off due to physical face-down detection while half-open.
- Fold/unfold repeatedly while on each page and while night override/blanking or
  editing is active. Check single task and no unintended re-launch. Test Samsung
  Continue apps on cover screen on/off and Flex Mode Panel on/off.
- Test auto landscape / charging-only / pauses / excluded apps and locked screen,
  screen-off wake and unplugging. Legacy trigger may not classify Flex correctly.
- Measure battery sleep, charging transitions, night mode, low refresh and
  proximity wake lock before/after transitions. Verify privacy on lock screen.
- Repeat with Activity recreation and process death; check state restoration and
  no duplicated sensor listeners. Split-screen and font scale require visual QA.

## Pixel 9 Pro XL regression suite
- Compare upstream vs branch: landscape both directions, hold/rearm/portrait
  exit, on-demand with rotation lock, app exclusion, pause and charging gates.
- Manual/QS/notification launches, face-down and wake, battery timeout, night
  override, sunrise, smart rotate, photos and media; no visual change in baseline
  landscape. Check screen off/lock, background restart and battery use.
- Run emulator unit/UI tests where possible; physical device is the release gate.

Remaining work: calibrate optional background Flex detector on hardware; improve
book and tabletop dual-pane UX, validate widget scaling/edits, verify battery
sleep deadlines and launch transitions in One UI. No device-specific thresholds
or claims of verified physical compatibility yet.
