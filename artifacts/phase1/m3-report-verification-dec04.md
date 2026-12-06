# M3 session reports - 2026-12-04

JSON paginated and CSV course-scoped report endpoints share one aggregate query.
Only first-open roster memberships count. Draft/future unopened sessions do not
count; reopening does not duplicate membership. Withdrawals preserve historical
membership. Empty opened sessions count in course totals without creating student
denominators. ON_TIME + LATE is present; all frozen memberships, including EXCUSED
and UNRECORDED, form the denominator. CSV identifiers escape spreadsheet formulas.

Headless SQLite HTTP/policy suite: PASS, exit 0, 22 tests + 33 subtests,
237 UTC deprecation warnings. Evidence: m3-session-headless.log / .xml.
Added regressions verify withdrawal, reopening, zero roster, future drafts,
corrections, JSON/CSV agreement, paging, authorization and formula identifiers.
SQLite does not prove PostgreSQL locking/migrations; those remain NOT RUN.
Android report UI/export integration pending. Device/Iris tests NOT RUN.
