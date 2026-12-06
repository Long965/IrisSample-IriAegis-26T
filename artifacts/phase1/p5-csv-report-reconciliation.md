# P5 CSV/report reconciliation — 2026-12-05

This updates only requirements affected by P5. It is not a new Phase 0 audit or whole-phase acceptance. Source and named evidence were inspected; previous commands were not rerun for this reconciliation.

| Requirement | Implementation/evidence | Remaining |
|---|---|---|
| CSV template, UTF-8/BOM, validation and duplicate/no-overwrite rules | `csv-template-export.log` (58 focused headless cases, build/lint); parser/import source | Android provider UI NOT RUN |
| Preview, row errors, confirmation, bounded reading | `csv-bounded-reading.log` (45); teacher/subject retained preview evidence in execution ledger | Device large-file UX NOT RUN |
| Progress reflects committed records; rotation/cancellation and identity change | `p5-csv-progress-android-retry.log` (28), `p5-csv-generation-android.log` (108, BUILD SUCCESSFUL) | Device acceptance NOT RUN; not a hardware performance benchmark |
| Student roster and legacy attendance CSV | `student-roster-export*` and prior 30-case attendance export evidence in ledger | Legacy dates are explicitly separate from session eligibility |
| Student/course/session/date session reports and shared JSON/CSV projection | `session_reports.py`, `session_routes.py`, `AttendanceSessionRepository.java`, `AttendanceSessionActivity.java`; `p5-report-identity-backend.log` (32 +33 subtests, SQLite); `p5-report-identity-android-retry.log` (24, build/lint) | Device export/UI NOT RUN; PostgreSQL runtime NOT RUN |
| Denominator, absent/late/present, no future draft eligibility | First-open frozen roster; all statuses including UNRECORDED; present ON_TIME+LATE. `test_session_reports.py` covers withdrawal/reopen, zero results/empty roster, UTC leap-day boundaries, shared CSV and formula-safe IDs | Do not equate UNRECORDED with confirmed ABSENT; future DRAFT excluded, opening future session rejected |
| Super Admin report by teacher | Dedicated backend JSON/CSV and Android read-only teacher report; explicit CURRENT_COURSE_ASSIGNMENT scope. p5-teacher-report-sqlite.log/.xml:27 passed; p5-teacher-report-TEST-*.xml:28 headless passed | Device UI/export and PostgreSQL NOT RUN; current assignment is not historical teacher ownership |
| Visual charts for session reports | Five validated status counts with accessible text; p5-session-chart evidence24 headless, subsequent teacher-report suite28 headless | Device rendering NOT RUN; no fabricated Iris totals |
| Verified Iris registered/unregistered counts | No verified real-Iris source; Face flags cannot substitute | BLOCKED real SDK/hardware; preserve unavailable state |

Next: reconcile remaining audit coverage, including offline CRUD and actual CSV file-save events, before P6. Teacher Android log reports BUILD SUCCESSFUL with assembleDebug/lintDebug completed; terminal wrapper exit1 is retained as a discrepancy, not described as exit0. Preserve all device/PostgreSQL limitations. CP5 remains unchecked.
