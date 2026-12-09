# Vietnamese assistant and smart search — 2026-12-09

Status: READY_FOR_USER_DEVICE_TEST / IMPLEMENTATION COMPLETE / CLOSED AFTER HANDOFF.

Final continuation: user explicitly forbids API/backend changes. Completed the
Android-only six-intent local TF-IDF assistant and scoped smart search; backend
diff empty. No provider calls/keys, generative chatbot, voice, date interpretation
or AI-generated statistics. Actual final54 JVM/Robolectric cases/8 suites PASS,
0 failures/errors/skips; assembleDebug/lintDebug PASS,exit0,6m26s,0 lint errors and
666 warnings.18 source hashes unchanged after verification. Final evidence:
assistant-20261209-summary.json, -source-manifest.json, -final-results/,
-final-lint.xml and -android-final.log. Initial50-case passing run retained;
overlapping cases are not summed. Old interrupted/search-only entries below are
historical and superseded, never silently relabeled PASS.

APK: app/build/outputs/apk/debug/app-debug.apk, SHA256
c9ff4d0108eb613ff12e5141ca6c121ee70278c10816a8b26bcc58aa4b82687e.
Not installed. Device/live backend/real Iris NOT RUN; user checklist in
docs/harness/USER-DEVICE-TEST.md and demo/algorithm in ASSISTANT-DEMO.md.
No commit/push, device/emulator operation, production write or global changes.
No active owned wrapper/test worker observed after completion. Existing WIP,
other task's merge history and paused ios/ preserved. No temporary compaction
configuration entry existed to remove. Further device acceptance belongs to user.

## Continuation: app-only assistant

The user explicitly clarified that backend/API belongs to another team and must
not be extended. This supersedes the language-API blocker below. Temporary new
backend route/planner and Android HTTP bridge were removed by a targeted patch;
backend diff verified empty. No provider configured, downloaded or called.

AssistantIntentModel now performs local TF-IDF nearest-example classification
using48 synthetic utterances/six supported read-only intent classes. Explicit
role/unsupported-operation guards, score/margin abstention, entity extraction,
confirmation buttons and clarification messages are integrated with search.
This is a bounded intent assistant, not a generative chatbot, no date filters or
generated summaries. See docs/harness/ASSISTANT-DEMO.md.

Initial Android run session88481:50 tests/7 suites PASS,0 failures/errors/skips;
assembleDebug PASS; lint running at checkpoint time. XML preserved in
assistant-20261209-initial-results/. Additional Student/API23 pagination/retry/
session/history-entry tests added after the initial compilation; final run needed.
Production change after initial compilation is a Student API construction method
extraction for deterministic mocked tests, retaining the same existing API/client.
Four API23 comparator lint defects from the other merge task were fixed without
suppression, and map default methods were avoided in the new classifier.

Earlier interrupted-run evidence below remains historical and is not relabeled.

## Scope and implementation

User approved adding the Vietnamese assistant and smart search to the existing
Android app; iOS remains paused. No commit/push or device operation was performed
by this task. Existing work and the concurrently running VS Code merge were retained.

- Local search: Vietnamese diacritics/case normalization, token reordering,
  prefixes and one insertion/deletion/substitution per token of at least four characters.
  Query length capped at 200 characters. Results ranked, twenty displayed at a time.
- Staff: only current assigned courses/enrolled active students for teachers;
  active students/all courses for Super Admin. Identity/role checked and destination
  ownership/membership checked again before opening. No passwords, contact data,
  photos, biometric vectors or database dumps projected into the search index.
- Student: uses the authenticated own-course API, explicit load-more pagination,
  course preview and own-profile/history/session-result tabs. Never searches staff
  SQLite cache. No other Student identity accepted through an Intent.
- Read-only function destinations and report help. No arbitrary Intent/model
  command execution or automatic file creation/email/data change.
- Entry buttons on staff dashboard and Student self-service. Shared FeatureUi
  styles, input label, IME search, debounced background ranking, stale-result guards.

## Actual verification

PASS: four standalone JVM/JUnit engine cases (UTF-8 javac + JUnitCore), exit 0.
Evidence: smart-search-20261209-standalone.log; compiled classes in matching
-standalone/ directory. These cover accents, reordered words, prefixes, mild
typos, entity types, unknown/destructive requests, query bounds and locale.

Android Gradle invocation: smart-search-20261209-initial.log, exit -1, deliberately
interrupted by this task when a separate VS Code merge/verification became active
in the same checkout after the initial process check. Wrapper 26136 and its own
child private daemon 29844 were identified by command line and parent relationship
immediately before stopping. No user task/IDE daemon/test worker/device was stopped.
The other invocation (wrapper 11940/private daemon 3084 at observation time) was
left running. These PIDs are historical evidence, never reuse them without checking.

The initial command included SmartSearch, NavigationState, StudentSelf and
WholeUiPresentation tests plus assembleDebug/lintDebug. It did not finish: do not
claim a passing test/build/lint result. Current production search classes appeared
in intermediate javac output, but concurrent source/build modifications prevent
using this as clean acceptance evidence. New Robolectric scope tests are NOT RUN
by a completed invocation of this task. Android build/lint/device acceptance is NOT
VERIFIED for this feature. Full device/real-service/real-Iris checks NOT RUN.

## Language model distinction and next action

User indicated that AI is in the repository. Searches of backend and Android
source found face recognition/model APIs, but no chat/language-model integration
(openai/gemini/ollama/anthropic/chat/completions/generateContent). Face recognition
does not interpret Vietnamese instructions. Local search is explicitly not an LLM.
Natural-language date filters, generated summaries and conversational clarification
are NOT implemented. No new AI provider, billing dependency or embedded API key added.

After the user's merge finishes, reread HANDOFF.md and recheck source conflicts and
active workers. Review search source against the merged schema, run the focused
tests/build/lint once in a stable checkout, and record actual results. Connect the
assistant only after locating the group's NLP endpoint contract or agreeing a
provider/proxy approach. Do not call the whole requested AI feature complete.
