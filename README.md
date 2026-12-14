<div align="center">

<img src="docs/images/icon.png" width="112" alt="BlastHint icon">

# BlastHint

**On-device move hints for Block Blast.** Combo-first planning, a non-touch overlay, no network, no auto-play.

[![CI](https://github.com/medoledo/BlastHint/actions/workflows/ci.yml/badge.svg)](https://github.com/medoledo/BlastHint/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/medoledo/BlastHint?display_name=tag&sort=semver)](https://github.com/medoledo/BlastHint/releases)
[![License: MIT](https://img.shields.io/badge/license-MIT-2E7D32.svg)](LICENSE)
[![Android 11+](https://img.shields.io/badge/Android-11%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com/about/versions/11)
[![No network](https://img.shields.io/badge/INTERNET-permission%20not%20requested-2E7D32)](PRIVACY.md)

<img src="docs/images/hero.gif" width="360" alt="BlastHint showing a three-move plan, then a Combo 35 clear, then a new plan">

</div>

> **Unofficial.** BlastHint is a fan-made hint assistant. It is not affiliated with Hungry Studio or Block Blast. It never performs gestures and never plays for you — you make every move. Some games' terms of service may restrict third-party assistance; use it at your own discretion.

## What it does

BlastHint reads the Block Blast board and tray through Android's screenshot API while hint mode is on, plans up to three moves with a combo-first solver, and draws the plan as a thin, non-touchable overlay. You still drag every piece yourself.

## Why BlastHint

- **Combo-first, not greedy.** The solver values keeping the chain alive, clearing now, and leaving a board that the *next* tray can clear — including double-line setups.
- **No flicker mid-drag.** A settle detector ignores tray-only transients and animated frames, so the plan does not jump while you are still moving a piece.
- **100% on-device.** The app does not request the `INTERNET` permission. No analytics, no ads, no accounts, no uploads.
- **No automation.** No `dispatchGesture`, no `canPerformGestures`, no MediaProjection, no root, no ADB, no auto-play.

## Features

- Three-move plan with numbered ghost rings, `CLEAR ×N` tags, and tray highlights
- Automatic combo tracking (chain multiplier capped at ×8, chain length displayed uncapped)
- Future-tray scoring: survival checks for 3×3, 2×3 and 1×5 pieces plus double-line setup probability
- Stable updates: fast reads in steady state, a second confirming read after animations
- Three-tap calibration, per-device thresholds, live tuning panel, and a debug parse view
- Android 11+ — no root, no ADB, no MediaProjection

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/images/hint-plan.png" width="300" alt="A three-move plan with numbered rings and tray highlights"><br><sub>Three-move plan</sub></td>
    <td align="center"><img src="docs/images/combo.png" width="300" alt="A combo clear with the overlay rings still visible"><br><sub>Combo clear</sub></td>
    <td align="center"><img src="docs/images/floating-button.png" width="300" alt="The floating HINT OFF button over the game"><br><sub>Floating button (HINT OFF)</sub></td>
  </tr>
</table>

## Install

1. Download the APK from [Releases](https://github.com/medoledo/BlastHint/releases/latest).
2. Open it and allow installing from this source if Android asks.
   - If **Google Play Protect** warns about an unknown app or offers to scan it, tap **More details → Install anyway** (or **Install without scanning**). If it refuses, temporarily turn off **Play Store → profile → Play Protect → ⚙ → Scan apps with Play Protect**, install, then turn scanning back on.
3. Open **BlastHint** and tap **1. Enable BlastHint**.
4. In Accessibility, turn **BlastHint** on.
   - **Android 13+:** if the toggle is greyed out, open **App info → ⋮ → Allow restricted settings** first, then try again.
5. Open Block Blast. A floating **HINT OFF** button appears.
6. Tap it. BlastHint asks for three taps to learn your screen layout (see below).

Requirements: Android 11 (API 30) or newer, Block Blast (`com.block.juggle`) installed, and the supported setup below.

## Supported setup (read this first)

BlastHint reads the board from pixels, so the game and device must look the way it expects.

**In Block Blast**

- **Use the Default theme/skin only.** Other themes change block colours, highlights and the board/tray background. BlastHint will misread the board or show `READING…` / `NO MOVES`. Switch back to the Default theme before playing — threshold tuning is not a fix for custom themes.
- Play in **portrait, full-screen** with the game's default layout. Avoid split-screen, pop-up view, or a floating game window.

**On your device**

- Keep **display size and font size at default** (Settings → Display). BlastHint calibrates to the exact layout; unusual scaling moves the board and tray.
- **Turn off colour-altering modes while playing:** Night Light, eye comfort/blue-light filter, extra dim, grayscale, colour correction or colour inversion. They change the pixel colours the reader depends on.
- **Battery:** set BlastHint to **Unrestricted** (Settings → Apps → BlastHint → Battery → Unrestricted) and enable **Auto-start / allow background activity** on Xiaomi/HyperOS, Samsung, Oppo/OnePlus, Vivo, Huawei and similar skins. Otherwise Android may kill the accessibility service or hide the overlay.
- **Turn off other overlays and "boosters":** screen dimmers, FPS meters, screen recorders and OEM game-turbo/cleaner overlays can block screenshots or overlays. Disable them if hints stop appearing.
- **Play Protect / sideloading:** see the install note above and the troubleshooting section if the APK is blocked.

If you change display size, font size, orientation or the game layout, restore the supported setup and recalibrate.

## First calibration

Tap the floating button and follow the three steps:

1. The **outer top-left corner** of the 8×8 board.
2. The **outer bottom-right corner** of the 8×8 board.
3. The **center of the middle piece** in the tray.

Coordinates are stored locally. Recalibrate if you change display size, font size, orientation, or the game UI. The theme must stay on **Default** — custom themes are not supported.

## Using it

- Tap the floating button to toggle **HINT ON / HINT OFF**.
- Long-press it for **Calibrate**, **Threshold tuning**, **Toggle debug view**, and **Close**.
- The overlay only draws while Block Blast is the foreground app.
- Tap HINT ON again whenever you want the plan refreshed. It updates automatically as the board changes.
- Keep Block Blast on the **Default** theme. If hints look wrong after a theme change, a game update, or a display setting change, restore the default setup and recalibrate.

## How it works

```text
AccessibilityService.takeScreenshot()
              │
              ▼
ScreenReader ──► 8×8 bitboard + up to 3 tray pieces
              │
              ▼
Solver ────────► combo-first DFS + future-tray scoring
              │
              ▼
HintOverlay ───► non-touchable rings, badges, combo chip
```

The solver searches legal placements of the current tray, applies line clears and the exact combo state after each move, then scores the resulting board for the *next* tray. See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the full pipeline, the 41-shape catalog, thresholds, and stability rules.

## Combo rules used by the solver

- Clear at least one line within every **3 placed pieces**. Up to two non-clearing placements are allowed; the third resets the chain.
- The **Nth clear** in a chain is worth **×N**, capped at **×8**.
- Points: 1 per placed cell, `10 × lines² × multiplier` for clears, **+300** for emptying the board.
- Clearing 2 lines in one move is worth 4× and frees more space, so the solver builds those setups for the next tray.

## Privacy and permissions

| | |
|---|---|
| `INTERNET` permission | **Not requested** |
| Screen capture | `AccessibilityService.takeScreenshot()`, only while hint mode is on |
| Screenshots | Processed in memory and recycled; never written to disk |
| Stored data | Local settings only: calibration, thresholds, combo counter |
| Debug view | Optional; while open it writes a text parse dump in app-specific storage |
| Backups | Disabled (`allowBackup="false"`) |
| Gestures | None — `canPerformGestures` is not declared |
| Analytics / ads / accounts | None |

The accessibility API is the only non-root way to draw over another app and capture its screen. BlastHint does not read text content, does not perform gestures, and does not modify the game. See [PRIVACY.md](PRIVACY.md) for details.

## Compatibility and limitations

- Android 11+. **Default Block Blast theme/skin only** — custom themes are unsupported and break board reading.
- Portrait, full-screen, default display size and font size; Night Light, eye comfort, extra dim, grayscale and colour filters off.
- Only the `com.block.juggle` package is recognized.
- Calibration is per device and per layout. Recalibrate after game UI updates or display changes.
- Devices with unusual colour calibration may need `Threshold tuning` within the default theme; the debug view shows exactly what was parsed.
- No auto-play, no gesture injection, no other games (yet).
- Sideload-only. Not on Google Play.

## Troubleshooting

**Play Protect blocks the install or says "Unsafe app blocked"**
BlastHint is sideloaded, not distributed through Google Play, so Play Protect may warn. Tap **More details → Install anyway** (or **Install without scanning**). If it refuses, open **Play Store → profile → Play Protect → ⚙**, temporarily turn off **Scan apps with Play Protect**, install, then turn scanning back on. Alternatively install with `adb install BlastHint-*.apk` from a computer.

**You are using a custom theme/skin**
Switch Block Blast back to the **Default** theme, then recalibrate (long-press → **Calibrate**). Other themes change the colours and background the reader was tuned for; BlastHint is not expected to work with them.

**Hints stop, the overlay disappears, or the service is killed in the background**
Set BlastHint to **Unrestricted** battery use, enable **Auto-start / background activity** on OEM skins (Xiaomi/HyperOS, Samsung, Oppo/OnePlus, Vivo, Huawei), and disable game boosters or other overlays. Re-enable BlastHint in Accessibility if the system turned it off.

**The toggle is greyed out on Android 13+**
Open **App info → ⋮ → Allow restricted settings**, then enable the service again.

**The overlay says `READING…`, shows a red `?`, or marks the wrong cells**
First confirm the supported setup: **Default** theme, portrait/full-screen, default display and font size, and Night Light, eye comfort, extra dim, grayscale and colour correction off. Then recalibrate. If one tray slot is unreliable, long-press → **Threshold tuning**; watch the debug view and adjust `V`, `S`, `BG` and `BR` until the board and tray match the screen.

**No overlay appears**
Check that BlastHint is enabled in Accessibility, that hint mode is on (`HINT ON`), and that Block Blast is the foreground app. The overlay hides outside the game.

**The plan lags or updates slowly**
Steady reads use a 300 ms budget (600 ms when the board is in danger), and confirm changes with a second read to avoid mid-drag flicker. A busy board can take a moment.

**The combo counter looks wrong**
BlastHint mirrors the game's rule: three non-clearing placements reset the chain. Leaving the app does not reset the game's combo, and BlastHint keeps it too. Starting a new game (empty board) resets it.

**The plan changed after a game update**
The game moved its UI. Recalibrate, and if needed tune the thresholds.

## Build from source

Requirements: JDK 17 and Android SDK 34 (or set `ANDROID_HOME` / `local.properties`).

```bash
git clone https://github.com/medoledo/BlastHint.git
cd BlastHint
./gradlew test assembleDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

For signed release builds, see [docs/SIGNING.md](docs/SIGNING.md). Never commit a keystore or its passwords.

## Contributing

Bug reports, device reports, and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) first. Questions and tips go to [Discussions](https://github.com/medoledo/BlastHint/discussions).

## License

MIT © 2026 Mohammed Essam. See [LICENSE](LICENSE).

## Disclaimer

BlastHint is an unofficial fan project and is not affiliated with, endorsed by, or sponsored by Hungry Studio. Block Blast and its assets belong to their respective owners. BlastHint does not modify game files and does not automate play. Using third-party assistants may violate the game's terms of service; you are responsible for how you use it. The software is provided "as is", without warranty of any kind.

---

If BlastHint saves your combo streak, consider starring the repo — it helps other players find it.
