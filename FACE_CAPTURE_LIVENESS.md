# Face Capture & Liveness

Branch: `feature/face-capture-liveness`, based on `origin/main` (`cf5e958d`).

The existing camera preview, rotated face crop, FaceVerification embedding/matching, LivenessLogic challenges and AntiSpoofHelper are reused. Models and thresholds are unchanged.

Check-in always requires active Liveness followed by passive anti-spoofing, including photo-only and legacy callers. `require_liveness=false` no longer bypasses this requirement. Registration remains manual capture.

Each recognition frame belongs to a Liveness session. Pause, surface loss, missing/multiple faces, failure or challenge restart revokes that session. Checks before matching and result delivery prevent an old frame from returning success after revocation. Photo-only staging also deletes a stale temporary result. Anti-spoof initialization failures fail closed.

## Verification

- PASS: 30 focused headless JVM/Robolectric tests, five suites, zero failures/errors/skips. Includes five new gate/activity regression cases and existing Liveness, embedding conversion and similarity tests.
- PASS from task log/artifacts: `:app:assembleDebug`, `:app:lintDebug`; Gradle reports `BUILD SUCCESSFUL in 3m 34s`. PowerShell tool wrapper returned exit 1 despite the Gradle success/zero batch error; this discrepancy is retained rather than reported as a clean command exit.
- NOT RUN: emulator, physical device, real camera/matching/spoof resistance and real Iris. No device operations performed.

Lint report contains zero errors and 654 warnings; no claim that all warnings are resolved.

Local evidence: `face-liveness-verification.log`, `app/build/test-results/testDebugUnitTest/TEST-*.xml` and `app/build/reports/`.

## User device checks

1. Check-in still requests all Liveness challenges when `require_liveness=false`.
2. Successful challenges and a matching identity return success; a wrong identity never does.
3. Failed challenges, photo/video spoofing and unavailable anti-spoof model never return success.
4. Face loss, multiple faces, camera surface recreation and background/resume require fresh Liveness; delayed results from the old session are ignored.
5. Verify Liveness/matching timeout UI and photo-only behavior; confirm registration capture still works.

Original workspace `D:/HKDN/IrisSample-Android-Team2` remains on main with its uncommitted upgrade work preserved. No commit or push performed. Scoped continuation notes are saved locally in `docs/harness/HANDOFF.md` and `CHECKLIST.md` (ignored by the repository's existing personal-documents rule).
