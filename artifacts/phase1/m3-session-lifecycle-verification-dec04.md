# M3 lifecycle checkpoint — 2026-12-04

Classification: MISSING -> implementation in progress. Phase 3 acceptance incomplete.

Implemented additive session, immutable initial roster and versioned state-event models/migration; scoped staff create/list/open/close/reopen/roster APIs; pure time/state policy. Reopening preserves identity, first opened timestamp and roster, including zero students. Legacy checkins remain separate. Contract: m3-session-contract.md.

- PASS (headless Python): `python -m unittest discover -s backend/server/tests/unit -p test_session_policy.py -v`, six tests, `OK`; m3-session-policy-unit.log. Covers offsets, overnight, invalid intervals, exact lateness boundaries and reopening/version policy.
- PASS (static): AST parsing six implementation/migration/integration-test files, command exit 0. This is syntax evidence only.
- NOT RUN: new PostgreSQL lifecycle HTTP tests in backend/server/tests/phase1/test_attendance_sessions.py. Dedicated guarded database unavailable; migration not applied. No API/concurrency acceptance inferred.
- NOT RUN / DEFERRED_TO_USER: all current device/UI/Iris behavior.

Still open: official result/correction model and endpoints, concurrent PostgreSQL cases, Android repository/UI integration, statistics/reporting and remaining Phase 4–6. Existing M2 evidence retained; no repeated Android build for backend-only edits. No device operations, production writes or commit/push.
