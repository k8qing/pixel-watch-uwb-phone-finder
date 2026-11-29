# Direction arrow (shelved 2026-11-29)

Snapshot of the 3D-arrow version of the watch UI, kept because the project has no git history.
These files are **not compiled** (they live outside `app/src`).

- `Arrow3DView.java` — software-rendered extruded 3D arrow with spring motion.
- `OrientationTracker.java` — rotation-vector sensor wrapper (device <-> world ENU).
- `FindingSession.java` — phone side: turned UWB azimuth/elevation + phone orientation into a
  world-frame direction (watch -> phone) and sent it as `/uwb/dir` (~6 Hz). Includes `DIAG` logging.
- `MainActivity.java` — watch side: mapped `/uwb/dir` into screen coordinates with the watch's
  orientation and drove the arrow. (Its `watchDiag` was mid-edit and has a stray placeholder line.)
- `Messages.java` — includes `PATH_DIR` and the `Direction` payload.

Why shelved: in the user's hands-on test the arrow directions were wrong. Unresolved suspects:
the azimuth sign (`AZ_SIGN`), compass disagreement between the two devices, and the phone lying
flat (Pixel UWB angle-of-arrival only works when the phone's back faces the watch).
The user chose a distance-only "shape fills the screen" UI instead.
