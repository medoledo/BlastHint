# Contributing to BlastHint

Thanks for helping. BlastHint is intentionally small, offline, and hint-only. Please keep it that way.

## Project principles

1. **Hint only.** No auto-play, no `dispatchGesture`, no `canPerformGestures`, no MediaProjection, root, or ADB. The player makes every move.
2. **On-device only.** No `INTERNET` permission, no analytics, no ads, no accounts, no remote config.
3. **No game assets.** Do not add Block Blast artwork, sounds, fonts, or data files. The launcher icon and overlays are original work.
4. **Do not modify the game.** No patching, hooking, or injecting into another app.
5. **Keep the solver testable.** `solver/` must stay pure Kotlin with zero Android imports.

## Setup

- JDK 17
- Android SDK 34 (`compileSdk = 34`)
- Set `ANDROID_HOME`, or create `local.properties` with `sdk.dir=...`

```bash
git clone https://github.com/medoledo/BlastHint.git
cd BlastHint
./gradlew test
./gradlew assembleDebug
```

The debug APK lands in `app/build/outputs/apk/debug/app-debug.apk`.

## Before opening a PR

```bash
./gradlew test lintDebug assembleDebug
```

If you touched the solver or perception code, add or update unit tests. If you changed the overlay or setup flow, attach a screenshot or a short GIF.

## Code map

| Path | Purpose |
|---|---|
| `MainActivity.kt` | Setup screen and accessibility status |
| `HintService.kt` | Accessibility service, hint loop, floating button, screenshots, persistence |
| `Calibration.kt` / `CalibrationOverlay.kt` | Three-tap calibration and storage |
| `ScreenReader.kt` | Bitmap → board bitboard + tray pieces + thresholds |
| `HintOverlay.kt` | Non-touchable plan overlay |
| `DebugOverlay.kt` / `TuningOverlay.kt` | Parse preview and live thresholds |
| `HintSettleDecider.kt` | Rejects transient reads during animations |
| `MoveObserver.kt` | Derives line clears from board changes |
| `solver/` | Pure-Kotlin board, pieces, catalog, search |
| `app/src/test/` | JVM unit tests |

Read [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the full pipeline.

## Rules of thumb

- Keep the overlay out of the areas `ScreenReader` samples. Rings, badges, and chips belong on cell edges, outside the board/tray bands, or in corners.
- Avoid capture-rate changes that exceed the accessibility screenshot throttle.
- Do not add permissions without discussing them in an issue first.
- Prefer small, focused commits with a clear message.
- Update the docs and `CHANGELOG.md` when behavior changes.

## Reporting bugs

Use the bug report template and include:

- BlastHint version and release tag
- device model, Android version, and `adb shell wm size` / `wm density`
- Block Blast theme/version if relevant
- steps to reproduce
- `adb logcat -s BlastHint` output
- a debug-view screenshot if the parse looks wrong

Remove personal information from screenshots and logs.

## Signing

Release signing is documented in [docs/SIGNING.md](docs/SIGNING.md). Never commit a keystore, `keystore.properties`, or passwords.

## License

By contributing, you agree that your contributions are licensed under the MIT
license in [LICENSE](LICENSE).
