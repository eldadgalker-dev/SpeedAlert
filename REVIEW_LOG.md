# REVIEW_LOG - change log and open items of a project (template)

Purpose: lets work be continued from any computer. Append new lines at the end of "Log"; never rewrite old lines. Keep "Open items" current. Line format: `YYYY-MM-DD HH:MM | COMPUTERNAME (upper case) | TYPE | text`. Types: SETUP, TEST, CHANGE, DECISION, OPEN, DONE. Rules and tool changes are logged in the main copy's log (ModelSetup), project notes here.

## Open items

1. (none yet)

## Log

## 2026-12-22: 0.4.40 (diff of app/src/main, one pass)
- copilot: 2 valid points, both fixed: `quiet()` ignored the beeps and the gap before a sentence; an unknown-limit road beside ours cancelled the match (`Roads.at`).
- codex: 4 points, none taken: the GPS on after 12 s without a decision is a deliberate fail-safe for a sensor without samples; pacing by the change of distance to the camera; `spoken()` when standing (no repeat is spoken then); `wakeTimeout` (it checks `lastDriving`).
