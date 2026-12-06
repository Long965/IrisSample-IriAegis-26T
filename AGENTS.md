# Temporary instructions: IriAegis 26T upgrade

These instructions apply only to the current upgrade of this repository.
Read `docs/harness/HANDOFF.md` before doing upgrade work, and after compaction or resuming a session.
If its Status is CLOSED, these temporary instructions are inactive.

## Current authorization

The user clarified that the upgrade is already running in VS Code: inspect actual progress and continue the existing approved work; do not restart Phase 0 or demand approval already given.
Read the historical approval scope and decisions in artifacts/phase1/EXECUTION-LEDGER.md and the latest handoff. The current continuation instruction preserves that scope, not new unrelated business decisions.
The user now explicitly forbids starting an emulator or running device tests. Leave device/emulator/UI E2E and real Iris tests to the user later. Do not launch, install on, wipe, operate or stop any emulator/device. Do not stop processes belonging to the user's running VS Code task.
Build, lint, headless JVM/unit/Robolectric tests and safely isolated backend checks may run as needed. Do not call Robolectric a device test.
Implement and verify the remaining phases within existing approval. Device-dependent checks are deferred to the user and do not by themselves prevent independent implementation work. Never mark deferred checks PASS or claim full acceptance of untested behavior.
Preserve all existing uncommitted work. Never reset, stash, clean, revert, commit or push without explicit authorization.
Do not start another build/device operation until checking whether existing operations are still running. Historical process/session IDs may be stale or reused.

## Continuity

Read the original requirements and existing audit/checklist/ledger via links in HANDOFF.md.
Reuse and reconcile existing work; do not restart the audit blindly or discard previous findings.
Complete one bounded task, record evidence and update HANDOFF.md and CHECKLIST.md before proceeding.
Keep going through independent tasks within the authorized phase until its acceptance criteria are met or actual user input is required.
An end-of-turn message alone is not a checkpoint. Save progress to disk regularly, not only at the end.
Do not claim auto-resume after process shutdown or unlimited quota.

## Verification and boundaries

Separate EXISTING, IMPROVE, MISSING, BUG, NEED CONFIRMATION from test verdicts.
Use PASS, FAIL, NOT RUN, BLOCKED only with accurate evidence; separate static review, JVM/mock, emulator, physical device and real Iris results.
Never copy passwords, tokens, biometric templates/vectors, private database dumps or personal student data to reports/logs.
No production database writes, destructive migration, real account creation, SDK/model/threshold changes or mock dashboard numbers.
Do not invent capabilities from face recognition to satisfy Iris requirements.
Phase 0 already exists. Reconcile only findings affected by current work; continue the current phase, without restarting its approval gate.
Record existing approval scope in HANDOFF.md and proceed phase by phase with checkpoints and permitted regression verification. Ask only about genuinely new required business decisions.
When this upgrade ends or the user cancels it, set CLOSED. Do not configure global Codex settings, scheduled tasks, startup services or global instructions.

## Context, quota and completion for this run

The user wants work to continue until the approved scope is implemented, waiting for quota reset when possible.
Save HANDOFF.md and evidence after each bounded task and before context compaction; retain requirements, decisions, failures, deferred tests and next action.
Use the client's native compaction when available. `/compact` is a client slash command, not a shell command: do not pretend to execute it through a terminal or treat writing it in a file as execution. If manual compaction is needed and the agent cannot invoke it, give the user the exact `/compact` action; after compaction reread HANDOFF.md.
Compaction reduces active context; it does not refund account quota.
If the client reports a quota/rate limit and a reset time, preserve that time and progress in HANDOFF.md if execution is still possible. Let native retry/wait resume if supported; do not spin or repeatedly send requests while quota is exhausted.
No external quota-reset watcher or verified VS Code auto-resume integration has been installed. If the client has stopped scheduling turns, mark WAITING_FOR_QUOTA / NEEDS_CLIENT_RESUME rather than falsely claiming an active waiting service. Resume from the checkpoint when the client can run again.
When implementation and permitted checks finish, report READY_FOR_USER_DEVICE_TEST with an explicit device/Iris test checklist. Do not claim all tests passed, production readiness or device acceptance from build/unit evidence. Close this temporary workflow after handoff unless the user requests further work.

## Automatic compaction enabled for this upgrade

Project .codex/config.toml sets model_auto_compact_token_limit = 64000. Use native automatic compaction; do not stop ordinary work to wait for the sleeping user to type /compact.
Continue saving checkpoints after each bounded task so the latest state is already on disk before automatic compaction. Reread HANDOFF.md after compaction.
The project must be trusted for its config to load. Do not assert this setting was loaded by an already-running session without checking effective configuration. Native model-default auto-compaction may already be active there.
At final handoff/cancellation remove only this temporary model_auto_compact_token_limit entry (and its associated temporary comments); preserve any other project configuration added later. Do not alter global settings.
This setting addresses active context only; quota-reset waiting/automatic resumption is still not installed or guaranteed.
