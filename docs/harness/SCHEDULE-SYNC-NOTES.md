# Smart Schedule / Sync Center client handoff

2026-12-10 follow-up: Student name/email/phone revision merge and explicit Local Face-to-session reconciliation are implemented in the new increment; see [CROSS-DEVICE-COLLABORATION.md](CROSS-DEVICE-COLLABORATION.md). Historical missing-version/mapping statements below describe the preceding delivery. Both updated clients and the new backend/migration are required; legacy clients retain timestamp behavior. This does not add generic all-table conflict merging or certified server biometrics.

Implementation: Android Java/XML, existing DatabaseHelper, AccessPolicy, WorkManager and sync API. No new backend endpoint, schema migration, recognition model or attendance rule is introduced.

## Schedule

Assigned teaching courses only, including for Super Admin. Canonical Vietnamese weekday/time strings and optional dd/MM/yyyy or ISO semester dates are interpreted in Asia/Ho_Chi_Minh. Invalid/reversed dates or invalid slots are omitted; no daily fallback. Overnight starts belong to their scheduled start day. Dashboard displays current and next-hour classes (up to three; full list available). The full screen shows eight days plus classes ended within ten minutes so the end reminder can lead to an existing session close/review screen.

Reminders are OFF by default and are bound to staff login epoch, server/account/mode/scope/generation. An opted-in six-hour planner enqueues unique one-time reminders for the next two days. Workers recheck login/session binding, preference, assignment, exact timetable occurrence and timeliness. Before-class alerts are discarded once class has begun; end alerts more than ten minutes late are discarded. Android Doze/OEM restrictions may delay or suppress work; this is not an exact alarm. Generic private notifications disclose no Student data. A tap may require login. Disabling/logging out invalidates old work; no automatic session close occurs.

## Sync

EXISTING: authoritative connected-constrained SyncWorker, server/account cache guards, local outbox PENDING/FAILED, deferred remote changes and timestamp-based backend resolution. Sync Center reads counts directly without calling the mutating getPendingChanges/retryFailedChanges functions. Counts represent device/server-account records, not people or attendance events. Local mode disables server sync and never advertises Local rows as ready to upload. Network state indicates connectivity, not API availability.

Offline demo boundary: use actual supported server-mode local mutations such as editing an existing synthetic Student profile. Online registration and online face attendance require the server; a network error must not create a success or an attendance queue entry. Group/kiosk are Local-mode daily attendance tools. Their daily records are not automatically mapped to explicit online session results, and switching modes must not be presented as that mapping. A separate authorized reconciliation protocol/business rule would be required before promising cross-model attendance synchronization.

IMPROVE: foreground two-second metadata refresh with stable rendering; manual enqueue and throttled screen-entry enqueue; running-state display; up to30 private metadata-only result records per server/account/scope, latest10 shown. Central syncWithScope instrumentation covers manual, periodic, foreground and session-drain executions without replaying listener results. No payload, raw server error, Student identifier, credential or biometric data is saved in result history.

IMPROVE: review up to20 editable Student overlaps from the latest200 deferred rows, requiring an actual pending/failed Student row with the same UUID. JSON payload fields are skipped; UI receives only authorized current Student identifiers/names and the owned course. Tap-time scope/overlap/permission checks precede the existing protected editor. No queue deletion, automatic overwrite or reset-all-failed action is exposed.

MISSING: version-aware two-device conflict detection/merge. Deferred rows may also represent dependencies; successful timestamp-based acknowledgements can consume overlapping edits without leaving a deferred row. Therefore this UI cannot promise to detect every simultaneous edit. There is no existing keep-local/keep-server/merge endpoint. A future backend design needs authoritative entity versions, expected-version writes, a conflict response/snapshot, field authorization and audited resolution before such actions can be implemented. No proposed version protocol is silently enabled by this delivery.

NOT RUN: real device notifications/background/Doze, network-toggle demo, real two-device/backend conflict behavior, UI accessibility/performance and real Iris. Follow USER-DEVICE-TEST.md. Build/headless results are recorded separately in artifacts/phase1/schedule-sync-20261210-checkpoint.md and the final summary.
