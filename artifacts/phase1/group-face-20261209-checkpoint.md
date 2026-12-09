# Group face direction — 2026-12-09

Status: IN_PROGRESS / INITIAL SOURCE ONLY / NOT RUN.

User approved adding the small-group face direction, then requested creating a
branch and pushing the work so far. Branch:
feature/android-assistant-group-face-20261209. Assistant/search implementation is
in commit8e12d449 with prior54-case/build/lint evidence; that evidence does not
verify the later group-face source.

Current group-face files only:

- GroupFaceMatcher.java: applies the existing MBF512 threshold to supplied
  candidates, rejects multiple above-threshold identities and repeated identities
  across faces. Suggestions only; performs no attendance writes.
- GroupFaceRepository.java: Local-only identity/course permission guard and
  retrieval of enrolled active students' existing MBF512 references.
- group_face_strings.xml: planned UI labels/help, not an integrated screen.

NOT IMPLEMENTED: group camera/Activity, full-resolution input/orientation,
multi-face detection/alignment/inference pipeline, preview, reviewed-candidate
handoff, navigation and tests. No model/threshold/SDK changes or new backend API.
Do not describe this checkpoint as usable group attendance or a tested feature.

Next implementation must preserve per-person attendance password, liveness,
time-window, membership and duplicate guards. A group photo does not establish
liveness. Proposed approach: recognize2–5 people as candidates using existing
ML Kit + MBF512, review IDs, then launch the existing individual authentication
flow for each candidate. Do not call candidates successfully recorded attendance.
Do not substitute Face for Iris or upload biometric vectors/real student data.

No group build/lint/JVM/device/live-service/real-face acceptance run yet. Existing
approved prohibition on device/emulator operations still applies. Preserve iOS
and unrelated untracked artifacts. User explicitly authorized commit/push of
current work; no merge to main or force-push authorized.
