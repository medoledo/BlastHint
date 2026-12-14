# Architecture

BlastHint is a hint-only Android accessibility overlay for Block Blast. It reads
the current board and tray from the screen, plans a short sequence of moves, and
draws that plan without touching the game. The player performs every move.

## Non-negotiable constraints

- Kotlin, Gradle Kotlin DSL, single `app` module.
- `minSdk = 30`, `targetSdk = 34`, `compileSdk = 34`.
- No third-party runtime libraries beyond AndroidX core/appcompat and coroutines.
- No synthetic input: no `dispatchGesture`, no `canPerformGestures`, no
  MediaProjection, root, or ADB.
- Screenshots come only from `AccessibilityService.takeScreenshot()`; the
  service declares `android:canTakeScreenshot="true"`.
- No `INTERNET` permission.
- Coordinates are absolute screen pixels, shared by screenshots and calibration
  taps (`MotionEvent.rawX/rawY`).
- `solver/` is pure Kotlin with no Android imports and is unit-tested on the JVM.

## Module map

```text
MainActivity              setup screen; accessibility status
HintService               AccessibilityService; overlays, screenshots, hint loop
 ├─ Calibration           persisted grid + tray calibration (SharedPreferences)
 ├─ ScreenReader          Bitmap/pixels → board bitboard + List<Piece?> + issues
 ├─ HintOverlay           draws the plan, combo chip, clear tags
 ├─ DebugOverlay          full-screen parse mini-map and live status
 ├─ TuningOverlay         on-screen threshold controls
 └─ HintSettleDecider     rejects transient reads during animations
solver/
 ├─ Board.kt              8×8 bitboard in a Long (bit index = row*8 + col)
 ├─ Piece.kt              shape cells + cached legal placement masks
 ├─ PieceLibrary.kt       41 standard/diagonal shapes + future-clear estimator
 └─ Solver.kt             combo-first best sequence + next-tray evaluation
```

Hint loop:

```text
IDLE → CAPTURE → PARSE → PLAN → DRAW → WAIT (300 ms, 650 ms when stable) → …
```

There is no auto-play mode.

## Hint loop and stability

`HintService` captures a screenshot at most every 250 ms, parses it off the
main thread, and recycles the bitmap immediately. It keeps the previous
confirmed board and tray signature and applies a new state only when
`HintSettleDecider` agrees:

- a signature equal to the confirmed one is kept;
- a tray-only change with an identical board is treated as a drag/refill
  transient and ignored;
- any other change must repeat on two consecutive reads before it applies.

This is what prevents the plan from flickering to a wrong state while a piece
is still being moved or the game is animating a clear.

## Calibration

Three full-screen taps, in order:

1. outer top-left corner of the 8×8 board;
2. outer bottom-right corner of the 8×8 board;
3. center of the middle tray piece.

Stored locally:

```kotlin
data class SlotPoint(val x: Float, val y: Float)

data class Calibration(
    val gridLeft: Float, val gridTop: Float,
    val gridRight: Float, val gridBottom: Float,
    val slots: List<SlotPoint>,
    val miniCell: Float
) {
    val cell get() = (gridRight - gridLeft) / 8f
    val cellH get() = (gridBottom - gridTop) / 8f
}
```

Slot centers are derived at 1/6, 1/2 and 5/6 of the board width at the tapped
tray height. `miniCell` is the authoritative tray block pitch; values outside
0.28–0.58 of the board cell fall back to 0.42.

## Screen reading

### Theme and layout assumption

The reader is tuned for Block Blast's **default theme/skin** in portrait, full
screen, with default display size and font size and no colour-altering modes
(Night Light, eye comfort/blue-light filter, extra dim, grayscale, colour
correction/inversion). Custom themes and non-default display setups change the
colours and geometry the thresholds rely on and are **not supported**. Threshold
tuning is intended for device colour differences within the default look, not
for adapting to other themes.

### Board

- Estimate the board background from the median RGB at grid intersections and
  four inner board corners.
- For each cell, sample a 5×5 patch at its center. A cell counts as filled when
  enough pixels are bright/saturated **or** far from the board background.
- The second test catches dark saturated blocks; sparse sparkles do not cover
  enough of the patch. Thresholds are tunable at runtime.

### Tray

- Use the calibrated tray pitch, not noisy blob estimates.
- For each slot, scan a centered 5×5 block grid, trying both grid parities
  because the game centers each piece's bounding box.
- A block face must be bright/saturated and far from the tray background. The
  sampled cells are normalized and must match a known shape in `PieceLibrary`
  (lines, squares, rectangles, corners, L/J, T, S/Z, big corners, diagonals).
  This rejects over-segmented garbage.
- If the strict pass fails, a relaxed pass retries only the failing slots.
- Partial reads are allowed: an unreadable slot becomes `null` with an issue,
  and the remaining pieces still produce a hint.

The game's exact piece table is not published; the catalog is the common
41-shape set (37 standard shapes plus the diagonal ones).

## Combo model

- Clear at least one line within every **3 placed pieces**. Up to two
  non-clearing placements are allowed; the third resets the chain.
- The **Nth clear** in a chain is worth **×N**, capped at **×8** for scoring.
  The chain level itself keeps growing for display.
- Points: 1 per placed cell; `10 × lines² × multiplier` per clear; **+300** for
  emptying the board.
- A live chain has future value. The solver scores the final chain level, not
  only points already earned.

`MoveObserver` derives the lines cleared by the player's last move from the
board delta and the previous tray pieces, so the combo state stays in sync.
Leaving the game package does not reset the game's combo; BlastHint keeps it
too. An empty board (new game) resets it.

## Solver

- Board is a `Long` bitboard. Each piece caches all legal anchor masks.
- `Board.place` merges the mask and clears full rows and columns
  simultaneously.
- Search: distinct permutations of the available pieces, DFS over every legal
  placement, applying clears and the exact combo state after each move.
- Two-stage selection:
  1. A DFS uses 65% of the budget (300 ms in hint mode; 600 ms when the board
     is in danger) and keeps the best 48 complete plans by immediate points,
     board heuristics, and combo carry. Heuristics include holes, empty
     regions, transitions, largest region, near-full lines, fit for 3×3 / 2×3 /
     1×5 pieces, and crowding.
  2. Each candidate's final board is scored by `PieceLibrary`: probability a
     next-tray piece clears within the remaining combo window, probability of a
     double-line clear, and survival (room for the hard shapes and total legal
     placements).
- A reset of a live chain is heavily penalized; a high chain level increases
  the value of setup moves.
- If the tray cannot clear, the solver accepts the reset and maximizes the
  fresh-chain setup, preferring a reachable double-line clear.
- If the budget expires before a plan is recorded, a greedy single placement is
  returned — never a false `NO MOVES`.

Output is an ordered `List<Move(slotIndex, row, col)>` plus `linesByMove` so the
overlay can tag the clearing move.

## Overlays

`HintOverlay` draws up to three moves:

- cell ghosts are rounded **rings** that never cover cell centers;
- the primary/clearing move is brightest; clearing moves get a white ring and a
  `CLEAR ×N` tag;
- a combo chip shows `COMBO ×N`, `NO COMBO`, and `CLEAR IN 1/2/3` /
  `CLEAR NOW!`;
- order badges sit at the anchor cell's top-left corner;
- planned tray pieces get dashed outlines and a number below the band;
- unreadable slots show a red `?`;
- `NO MOVES` / `READING…` banners.

The overlay is `FLAG_NOT_TOUCHABLE` and stays visible during screenshots by
design; it deliberately never paints where `ScreenReader` samples.

`DebugOverlay` draws the parsed grid, parsed pieces, thresholds, filled count,
tray pitch, background color, and per-slot status. `TuningOverlay` exposes `V`,
`S`, `BG` distance and `BR` fraction with `−`/`+`, Reset and Close; values apply
live and persist.

## Persistence

`SharedPreferences` stores calibration, thresholds, combo state, hint-mode
state, and the floating button position. Backups are disabled. Normal hint mode
writes no files; the optional debug view writes a text parse dump while open.

## Tests

`./gradlew test` runs pure-JVM tests (52 as of v1.0.0):

- board clears, anchor recovery;
- solver legality, clear preference, combo order, 3-miss reset, timeout
  fallback, `linesByMove`;
- piece catalog completeness and double-line detection;
- synthetic screen frames: empty/filled boards, sparkles, dark saturated
  blocks, separated/merged tray shapes, diagonals, S/Z, bright backgrounds;
- settle logic and move observation.

`./gradlew assembleDebug` verifies the Android build; `lintDebug` runs Android
lint.

## Non-goals

No autonomous play, no drag/drop gestures, no finger-to-piece offset learning,
no `canPerformGestures`, no MediaProjection/root/ADB, no network, no game file
modification.
