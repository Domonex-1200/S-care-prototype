# Fixture provenance

These are synthetic examples, not recordings or JSON exported on a device.

- `squat.json`, `plank.json`: development guide §3 examples, with formatting changes and a deliberately sparse start/end sample for squat.
- `lunge.json`, `push_up.json`: constructed synthetic normal cases in the schema verified against `PoseMeasurementExport.kt` at local Git commit `243bc8369708a2fee67d7453b9773f42f77eab0a` (PR #63).
- Test mutations and generated repetition rows: synthetic boundary/missing/invalid inputs. Never describe these as PR #63 original exports or clinical thresholds.

Units: degrees, timestamps/durations: milliseconds. `TRUNK_INCLINATION` and `SHANK_INCLINATION` are vertical-reference inclinations; `TRUNK_MINUS_SHANK` is a derived signed difference. Other exported metrics are interior angles. No frames, landmarks, images or account data are used.

- `squat-2x12-request.json`: synthetic complete record POST fixture adopted by the follow-up API implementation. Two completed sets with 12 accepted repetitions each; all knees 90° except set 2 repetition 3 at 120°. Pilot whole score 99; Korean improvement evidence `s2-r3-lowest-KNEE`. Used by the same real HTTP test on H2 and PostgreSQL 5433.
