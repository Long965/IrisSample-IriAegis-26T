# M3 session contract — approved policy, 2026-12-04

User approved assigned teacher/Super Admin management, existing lateness rules,
reason/history for corrections, multiple sessions per day, first-open roster
snapshot, and reopening closed sessions. Earlier unanswered/no-reopening notes
are superseded. Implementation and verification verdicts are recorded separately.

## Boundaries and interface

- Online authoritative session API; legacy `checkin_history` remains untouched.
  No synthetic sessions from schedules, no Iris capability inferred from face.
- `POST /subjects/{subject_id}/sessions`: caller-generated session UUID, title,
  `starts_at`, `ends_at` (offset-qualified ISO timestamps). UUID makes retry safe;
  identical retry returns existing session, different content conflicts.
- `GET /subjects/{subject_id}/sessions`: paginated actual sessions only.
- `POST /subjects/{subject_id}/sessions/{session_id}/state`: `state` OPEN/CLOSED,
  `expected_version`; optimistic conflict after concurrent edits, identical target
  state retry is a no-op. DRAFT -> OPEN -> CLOSED -> OPEN; DRAFT cannot close.
- First OPEN is disallowed before scheduled start or outside course semester dates.
  It snapshots nondeleted student/enrollment rows (including an empty roster).
  Existing `enrollment_status` describes legacy biometric enrollment and is not
  treated as membership validity. Withdrawals use `deleted_at`. Reopening retains
  first `opened_at`, original roster, records, and all state history.
- New result key `(session_id, student_id)` references that immutable roster.
  Result methods FACE/MANUAL are explicit; IRIS is unavailable pending real SDK
  integration. MANUAL is an explicit staff correction with reason/audit; user explicitly approved trusting the authorized teacher application's local
  FACE success assertion for a selected session (2026-12-04). Backend does not
  independently verify the biometric match. IRIS assertions remain unsupported.
- Preserve `AttendanceTimeUtils`: [start,start+15m] ON_TIME;
  (start+15m,end] WAIT_END; (end,end+15m] LATE; otherwise CLOSED.
  Absolute UTC instants preserve overnight boundaries. Reopening does not extend
  these automatic windows; authorized reasoned corrections remain available.
- Corrections retain original result plus append actor/time/reason/before/after;
  audit and result update share one transaction. Do not expose credentials,
  vectors, photos, tokens or personal roster data in evidence.
- Lock ordering matches existing writes: staff, course, then session. Revalidate
  token/assignment after locks. Snapshot must serialize with enrollment writes.
  PostgreSQL integration/concurrency/migration checks require isolated test DB;
  SQLite/pure unit tests cannot certify these guarantees.

## Android target interface

`AttendanceSessionRepository`: list/create/setState/getRoster/getResults/correct;
no blind replay of writes on timeout, refresh and reconcile by UUID/version.
Course detail exposes session controls only to assigned teacher/Super Admin.
New attendance must select a session; legacy rows remain labelled separately.
Statistics use first-open roster, only actually opened sessions, and explicit
zero attendance; DRAFT/future schedules never contribute to the denominator.

## Reasoned manual result API

- `POST /subjects/{subject_id}/sessions/{session_id}/results/{student_id}/corrections`:
  client UUID `event_id`, `status` ON_TIME/LATE/ABSENT/EXCUSED, required `reason`
  (1–1000 characters), `expected_version` (0 for no existing result). The session
  must have opened and the student must belong to its frozen roster. Closed
  sessions may be corrected by authorized staff. Current enrollment changes do
  not rewrite historical membership. Updates are explicitly MANUAL; callers
  cannot submit a FACE/IRIS claim through this route.
- Same event UUID/content/actor is a no-op retry, returning the event and current
  result. Reused UUID with different content conflicts. Stale result version
  conflicts; audit and current projection commit atomically. Original and every
  before/after remain available in version order.
- `GET .../results`: frozen roster joined to current result, explicit UNRECORDED
  where no result exists, actual roster count and status counts including zero.
  UNRECORDED is distinct from an explicit ABSENT correction.
- `GET .../results/{student_id}/history`: scoped actor/reason/time/before/after.

Backend lifecycle and manual correction endpoints are implemented. Headless
SQLite HTTP checks verify logic only, not PostgreSQL locking/migration/runtime.
Android integration, verified biometric submission, reports and full Phase 3
acceptance remain open.

## Trusted teacher FACE submission (approved 2026-12-04)
POST .../results/{student_id}/face accepts only event_id(UUID) and expected_session_version. No client status/time/score/template is accepted. Authorized teacher/Super Admin, original roster, OPEN state and current session version are required; server UTC computes the existing ON_TIME/LATE window. WAIT_END/CLOSED windows reject. First result only; existing results require reasoned manual correction. Same UUID/actor/student retry returns saved event/current result without overwriting a later correction. Immutable event records method FACE and explicit trusted-teacher-device reason. Reopening never extends the automatic window. Android retains the password/reference/automatic Face pipeline; success is sent only for the matching pending student and selected session, with no legacy daily write or offline replay.
