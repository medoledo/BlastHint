# Privacy

BlastHint is designed to work entirely on your device.

## Summary

- The app **does not request the `INTERNET` permission**.
- There are no accounts, analytics, ads, trackers, or crash-reporting services.
- Screenshots are captured only while hint mode is on, processed in memory, and recycled. They are not saved to disk or sent anywhere.
- The only data the app saves is local configuration: calibration points, perception thresholds, and the combo counter.

## What the app accesses

BlastHint uses an Android `AccessibilityService` to:

1. Know when Block Blast (`com.block.juggle`) is in the foreground.
2. Take a screenshot with `AccessibilityService.takeScreenshot()` while hint mode is active.
3. Draw a non-touchable overlay above the game.

The service does **not** declare `canPerformGestures`, does not inject touches, does not use MediaProjection, root, or ADB, and does not read text content from other apps.

## What is stored

Local `SharedPreferences` on your device:

- board/tray calibration points and tray scale
- perception thresholds (`V`, `S`, background distance, bright fraction)
- combo level and non-clearing streak
- floating button position and whether hint mode was last on

Android backups are disabled (`android:allowBackup="false"`).

## Debug view

The optional debug view shows what the parser sees. While it is open, BlastHint writes a plain-text parse dump (`blasthint_last_parse.txt`) into the app's external files directory so you can attach it to a bug report. Close the debug view to stop writing it. Clearing the app's storage deletes it.

Normal hint mode does not write diagnostic files.

## Data deletion

Uninstalling BlastHint removes its settings and app-specific files. You can also use Android's **App info → Storage → Clear storage** at any time.

## Network

There is no networking code in the app and no `INTERNET` permission in the manifest. You can verify this yourself in `app/src/main/AndroidManifest.xml` and the merged manifest of any release APK.

## Contact

For privacy questions, open a discussion or issue at
https://github.com/medoledo/BlastHint
without including personal information.
