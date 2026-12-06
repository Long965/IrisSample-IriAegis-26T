# Final permitted verification and handoff - 2026-12-06

Status: READY_FOR_USER_DEVICE_TEST. Temporary upgrade workflow CLOSED after this handoff. This is completion of independent implementation and permitted checks, not full acceptance of every original requirement or production readiness.

## Implemented scope

Existing approved phases reused and reconciled: three-role access; Student own data/contact/account administration; course/enrollment and retained history; multiple sessions per day, first-open frozen roster and reopening closed sessions; reasoned result correction/history; approved automatic Face assertions for the selected session; actual-data dashboards, profile/list navigation, roster filtering/paging; reports/CSV, restricted mutation/transfer audit, cache/backup/session lifecycle guards and legacy database migration. See the [51-ID reconciliation](p6-final-acceptance-reconciliation.md) for precise boundaries and source evidence. Face is trusted from the authorized teacher app, not verified biometrically by the server.

## Actual verification

| Environment | Result | Evidence |
|---|---|---|
| Android headless JVM/Robolectric | PASS:110 suites,853 tests,0 failures/errors/skips | [XML summary](p6-android-current-regression-summary.json), [XML directory](p6-android-current-regression-green-xml/) |
| Android debug build and lint | PASS: terminal exit0, BUILD SUCCESSFUL in8m24s;0 lint errors,660 warnings | [Log](p6-android-current-regression-retry.log), [exit](p6-android-current-regression-retry.exit.txt), [lint XML](p6-android-current-regression-green-lint.xml) |
| Isolated backend SQLite/mock, local Python3.12 | PASS:189 tests plus33 subtests;0 failures/errors/skips;2011 warnings,126.24s | [Log](p6-backend-final-unit.log), [XML](p6-backend-final-unit.xml) |
| Current emulator/device/UI/camera/Face/performance | NOT RUN; deferred to user | [User checklist](../../docs/harness/USER-DEVICE-TEST.md) |
| Live PostgreSQL migration/concurrency, Redis, Linux image, hosted CI, SMTP/release TLS | NOT RUN | [Runtime review](p6-dependency-runtime-review.md) |
| Real Iris | MISSING integration / BLOCKED: verified SDK/license/hardware and integration work required | [Feature matrix](p6-final-acceptance-reconciliation.md) |

Earlier focused test counts overlap these regressions; do not sum them. Historical whole838-test evidence predates the final edits. The first current whole run failed with native JVM memory exhaustion, not an assertion verdict; [failure log](p6-android-current-regression-native-memory-fail.log) remains preserved. The successful retry used one worker with512m test heap, forkEvery10, a384m Gradle daemon and reduced compiler/native memory. [Preserved init](p6-final-regression-memory.init.gradle) affects verification only.

Successful command (PowerShell, JAVA_HOME set to local JDK21):

```powershell
.\gradlew.bat --no-daemon '-Dorg.gradle.jvmargs=-Xmx384m -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=64m' --max-workers=1 -I artifacts/phase1/p6-final-regression-memory.init.gradle :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --console=plain
```

## Artifact identity

- APK: `app/build/outputs/apk/debug/app-debug.apk`,76108640 bytes, last write2026-12-06T14:52:24.9855160+07:00.
- APK SHA256: `3018eec540a2e58049581a373a7e15acadefea2c165057dacb6edcc659c5e0b4`.
- [Source manifest](p6-current-source-manifest.json):503 selected source/configuration files; all unchanged after verification. Manifest SHA256 `ff6c3b70b8172c3de8335b252e0657e1a4ea0d06b5a277be2f76d4f572ebefd2`.
- Branch `main`, HEAD `2520bdb299c86551da1d5d373aaec193329495d1`; existing uncommitted work preserved. Manifest scope excludes documentation and temporary local compaction configuration; subsequent handoff edits do not change application source identity.

## Remaining work and limitations

No current headless assertion failures or lint errors remain in the recorded runs.660 lint warnings and2011 backend warnings remain; these are not a clean-warning claim. Device acceptance, real camera/Face accuracy, visual accessibility, provider/OS backup/restore, real upgrade and measured performance remain unverified. No performance percentage is claimed. Real Iris is not implemented by the Face flow; SDK/license/hardware alone do not complete its missing integration. Release signing remains intentionally blocked until a dedicated signing key is configured. Live service/deployment acceptance remains unverified.

Use [USER-DEVICE-TEST.md](../../docs/harness/USER-DEVICE-TEST.md), with test-only data and the APK hash above. It includes login/roles, account reset/contact restrictions, course/student navigation, session close/reopen/frozen roster, Face/network/retry/dedup/corrections, reports/CSV, audit, migration/encrypted restore, layout/accessibility and performance. Real Iris needs its prerequisites and implementation before enrollment/quality/duplicate/matching acceptance can run; an emulator cannot establish Iris acceptance.

No emulator/device was operated in this continuation, no production database writes, no commit/push, no SDK/model/threshold change. Temporary project64000 compaction entry removed at closure; global settings untouched. No quota-reset watcher or automatic VS Code wakeup was installed.
