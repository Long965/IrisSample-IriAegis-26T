# M3 Android session management verification - 2026-12-04

Implemented online session listing/creation, explicit open/close/reopen, frozen
roster results, reasoned manual correction and actor/history display. Course
detail provides the staff entry point. Legacy daily records remain separate.
Writes require captured identity, generation, scope, live local permission and
authorization at transmission. Unknown write outcomes require a read reload;
the UI does not automatically replay writes. Server authorization is authoritative.

The first headless run failed (exit 1, 9 tests / 4 failures): callbacks updated
views off the main thread under the headless runtime. Evidence retained in
`m3-android-session-first-failure.log` and `.xml`. Repository now explicitly
dispatches Retrofit callbacks onto the Android main looper.

The retry XML records 9 tests, 0 failures/errors/skipped. Covered: reopening with
expected version, no automatic replay after transport failure, mismatched result
scope, loss of identity on resume, missing course, offline denial, scope change
before transmission, identity changes and wrong-course mutation denial.
Transport is intercepted in process; these are JVM/Robolectric checks, with no
network server/device/biometric operation. `assembleDebug` completed in the same
retry log. That invocation ended exit1 because lint caught Consumer.accept
requiring API24 while minSdk is23. Evidence: m3-android-session-lint-failure.log.
Replaced Consumer with a local callback interface. Final retry94504: exit0,
BUILD SUCCESSFUL (1m42s), focused9/9 headless PASS, assembleDebug/lintDebug PASS.
Evidence: m3-android-session-verification.log and m3-android-session-headless.xml.

Remaining: verified biometric session submission, session-based course reports,
PostgreSQL migration/concurrency runtime, remaining Phase 3-6 implementation.
Device UI/rotation/layout and real Iris checks: NOT RUN / DEFERRED_TO_USER.
No claim of full Phase 3 acceptance. No migration applied, commit or push.
