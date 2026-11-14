# Attendance Bug Audit Implementation Plan

**Goal:** Fix verified permission, attendance date, and screen resource bugs in the integrated Android and Flask app.

**Architecture:** Flask authorizes each REST mutation using the current database role. Android keeps SQLite as the local cache and uses the Vietnam time zone for attendance dates. Cursor lifetimes close regardless of whether queries return rows.

**Tech Stack:** Flask, SQLAlchemy, PostgreSQL, Android Java, SQLite, pytest, Gradle.

## Tasks

- [ ] Add failing API tests: an `ADMIN` cannot create or promote administrators through sync or CSV import, and refresh requires an active account.
- [ ] Enforce role checks at the API boundary, including CSV type detection, and pass the API tests.
- [ ] Fix attendance date formatting and empty Cursor handling on Android; verify with focused checks and the Android build.
- [ ] Run the backend and Android test suites, review the diff, and push only project changes to the integration branch.
