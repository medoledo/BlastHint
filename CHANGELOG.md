# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
[Semantic Versioning](https://semver.org/).

## [1.0.0] - 2026-12-14

### Added

- Hint-only accessibility overlay for Block Blast: up to three planned moves
  with numbered rings, clear tags, tray highlights, and a combo chip.
- Combo-first solver: exact combo state, multiplier up to ×8, future-tray
  survival and double-line setup scoring, and a greedy fallback when the
  search budget expires.
- Screen reader for the 8×8 board and three tray slots, with a 41-shape
  validation catalog, partial reads, and per-slot diagnostics.
- Three-tap calibration, on-screen threshold tuning, and a debug parse view.
- Settle detection that avoids flicker while pieces are being dragged or the
  board is animating.
- Fully on-device operation with no `INTERNET` permission, no gestures, and no
  auto-play.
- Unit tests for the solver, board, piece catalog, screen reader, move
  observer, and settle logic.

### Security and privacy

- Android backups disabled.
- Normal hint mode writes no diagnostic files or screenshots.
- Diagnostics are written only while the optional debug view is open.
