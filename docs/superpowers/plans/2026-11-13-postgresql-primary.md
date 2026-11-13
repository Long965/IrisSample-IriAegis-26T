# PostgreSQL Primary Server Mode Implementation Plan

> **For agentic workers:** Implement tasks sequentially and verify each result. The work runs natively in this session.

**Goal:** Make PostgreSQL the shared authoritative store in Android Server Mode while SQLite acts as a cache and pending-change queue.

**Architecture:** Android communicates only with the Flask API. A one-time import handles existing Standalone data; normal sessions send only new outbox changes, then pull server changes into SQLite. Sync status is visible to the user.

**Tech Stack:** Android Java, SQLite, WorkManager, Retrofit, Flask, PostgreSQL.

**Spec:** `docs/superpowers/specs/2026-11-13-postgresql-primary-design.md`

## Tasks

1. Update `ServerSettingsActivity` and `LoginActivity` so full-cache enqueue happens only on first Standalone → Server transition. Verify login and manual sync no longer duplicate all rows.
2. Ensure Server Mode schedules background sync after login and refreshes when app returns to foreground. Verify one device's write reaches PostgreSQL and another device pulls it.
3. Tie sync cursor and cache to server URL so changing server does not reuse old `last_seq` or display stale rows. Verify URL change behavior.
4. Make pending and failed writes visible in Server Mode. Verify offline write reports pending and a successful sync clears it.
5. Update integration docs and Word report, then run Android build/unit tests, backend tests and emulator smoke tests.
