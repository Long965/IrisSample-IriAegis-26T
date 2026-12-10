# Dynamic QR - proposed Android/backend contract v1

**Latest local implementation, 2026-12-10:** additive Flask routes/migration and Student Mesh/RSSI/ANY context are now implemented locally. Read [STUDENT-CONTEXT-QR.md](STUDENT-CONTEXT-QR.md) for exact additions, verifier adapter, limits and untested boundaries. The historical SERVER NOT IMPLEMENTED statement below is superseded for repository source, not deployment. `enabled` remains false by default until trusted server-bound liveness, compatible server512 and shared rate store are ready. Capabilities additionally require `context_contract=IRIAEGIS_CONTEXT_V1`, exchange requires explicit `context_policy`, multipart commit additionally requires JSON `context` (policy version + measured signals). Existing Android clients lacking this addition are unsupported. Subject/session context APIs are included in the companion spec. No real backend migration/deployment authorized/performed by this document.

Status: ANDROID CLIENT IMPLEMENTED / HEADLESS VERIFIED, SERVER NOT IMPLEMENTED. Device/live-server acceptance NOT RUN. This is a proposed contract for the backend team, not documentation of existing routes. Keep `enabled=false` until the server can satisfy every verification requirement. No backend deployment, database mutation, threshold or model change is authorized by this document.

Machine-readable companion: [dynamic-qr.openapi.yml](dynamic-qr.openapi.yml). It describes the same four proposed routes and can be imported into API tooling. It is separate from the existing server OpenAPI so it does not advertise unimplemented endpoints as live capabilities.

The Local report/PDF and existing teacher-device features work independently. Student self-check-in is online only and must never use the teacher face-assertion endpoint, staff tokens, the staff SQLite cache, an offline attendance queue or a locally generated signing key.

## Trust and limitations

- A short-lived QR limits stale reuse; it cannot prevent live forwarding/screenshots within its lifetime. A signature/hash does not prove classroom presence. Remote enforcement needs a server-validated proximity policy and, where required, independent proximity evidence. Teacher-device GPS/BSSID settings are not automatically Student policy.
- The current Android capture performs local active liveness and passive anti-spoof, then returns a cropped JPEG. It does **not** produce cryptographic proof of those checks. A client boolean, this JPEG, a nonce in JSON or a client embedding cannot by itself prove active liveness to a server.
- `SERVER_FACE512_LIVENESS_V1` is a required server guarantee, not an existing capability: independently verify Face 512D against the authenticated Student, and verify fresh, Student/exchange-bound liveness through a trusted verifier. The backend team must implement/integrate that evidence path before enabling this contract. If the existing capture is insufficient for that verifier, negotiate a new capture contract and Android integration; do not silently accept this photo as proof.
- Do not claim that QR prevents all proxy attendance, that a static photo proves liveness, or that 50 students complete in 30 seconds without measurements.

## Common behavior

Use the configured server base URL, existing Bearer authentication and role/assignment checks. HTTPS is required outside explicitly isolated development. No redirects to other hosts. Return JSON without tokens/photos/vectors in logs or errors. Disable cache for tickets/exchanges. Bound request sizes, rate-limit by actor/course/session, apply existing token revocation and audit decisions without secrets/biometrics. Student identity comes only from its token.

All times below are integer UTC milliseconds. Android uses server time + measured round-trip time and monotonic elapsed time for display deadlines; server clocks decide validity. An operation UUID is generated once before prepare and retained for an ambiguous upload retry.

### GET `api/v1/attendance/qr/capabilities`

Authenticated staff or Student, no side effect. A successful enabled response must include:

```json
{
  "protocol": "IRIAEGIS_QR_V1",
  "enabled": false,
  "capture_contract": "LOCAL_ACTIVE_PASSIVE_PHOTO_V1",
  "verification_contract": "SERVER_FACE512_LIVENESS_V1"
}
```

`false`, 404 or 501 means unavailable. Android shows the backend-pending state and performs no check-in. Never return `enabled=true` merely because ticket issuance works.

### POST `api/v1/subjects/{subject}/sessions/{session}/qr/tickets`

Staff only; assigned course, OPEN session, matching optimistic version. Request:

```json
{"expected_session_version": 3}
```

Response 200:

```json
{
  "protocol": "IRIAEGIS_QR_V1",
  "subject_id": "COURSE-EXAMPLE",
  "session_id": "SESSION-EXAMPLE",
  "session_version": 3,
  "ticket": "OPAQUE_SIGNED_BASE64URL_TOKEN_AT_LEAST_32_CHARACTERS",
  "server_time_ms": 1796860800000,
  "expires_at_ms": 1796860820000
}
```

TTL 15-30 seconds inclusive. Ticket character set `[A-Za-z0-9_.-]`, length 32-768. QR text is exactly `IRIAEGIS-CHECKIN:1:` followed by the opaque ticket. The server owns signing keys, validates signature/issuer/audience/expiry/session binding and revokes tickets on close/assignment changes. Do not include signing keys or Student data. A ticket is multi-use by different eligible students during TTL; exchanges/commit are bound to one Student and one event. Scanning alone records nothing.

### POST `api/v1/student/me/qr-check-ins/prepare`

Student only. Request:

```json
{"ticket":"OPAQUE_SIGNED_BASE64URL_TOKEN_AT_LEAST_32_CHARACTERS","client_event_id":"11111111-2222-3333-4444-555555555555"}
```

Validate the ticket before creating a short-lived exchange. Require current Student in the frozen session roster, valid account, OPEN session, no already recorded result, and any configured server proximity policy. Response 200:

```json
{
  "protocol":"IRIAEGIS_QR_V1",
  "verification_contract":"SERVER_FACE512_LIVENESS_V1",
  "student_id":"STUDENT-EXAMPLE",
  "subject_id":"COURSE-EXAMPLE",
  "session_id":"SESSION-EXAMPLE",
  "exchange_id":"aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
  "client_event_id":"11111111-2222-3333-4444-555555555555",
  "server_time_ms":1796860801000,
  "expires_at_ms":1796860921000
}
```

Exchange lifetime at most 120 seconds so capture can complete after the display QR expires. Bind to Student/ticket/session/event; do not extend validity on retry. Replay prepare with the same actor/event must be idempotent or return a clear conflict. Recheck authoritative eligibility on commit.

### POST `api/v1/student/me/qr-check-ins`

Student only, multipart/form-data fields:

| Field | Value |
|---|---|
| `exchange_id` | UUID returned by prepare |
| `client_event_id` | Original event UUID, unchanged on retry |
| `evidence_kind` | `LOCAL_ACTIVE_PASSIVE_PHOTO_V1` (describes capture, not proof) |
| `photo` | `image/jpeg`, fixed filename `capture.jpg`, <= 2 MiB; app-owned liveness crop only |

There is deliberately no trusted `liveness_passed`, `face_matched`, Student ID override or client embedding. Independently enforce the verifier requirement above. If fresh server-verifiable liveness is unavailable, return 503 `LIVENESS_VERIFIER_UNAVAILABLE` and keep capabilities disabled. Do not record a provisional success.

Within a transaction recheck OPEN state, Student roster, exchange expiry/binding, independently verified Face512/liveness/proximity and existing attendance uniqueness; consume exchange and create result/audit atomically. Idempotency key `(authenticated Student, client_event_id)` must return the original authoritative result on an identical accepted retry, including after exchange expiry, and reject mismatched payload reuse. Compare semantic fields and photo digest, not raw multipart bytes (the MIME boundary changes between retries). No duplicate result/audit on a retry. Retain only data required by the team's approved policy; do not introduce a biometric retention policy here.

Response 200/201, only after committed and verified:

```json
{
  "protocol":"IRIAEGIS_QR_V1",
  "verification_contract":"SERVER_FACE512_LIVENESS_V1",
  "recorded":true,
  "method":"QR_FACE",
  "status":"ON_TIME",
  "student_id":"STUDENT-EXAMPLE",
  "subject_id":"COURSE-EXAMPLE",
  "session_id":"SESSION-EXAMPLE",
  "exchange_id":"aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
  "client_event_id":"11111111-2222-3333-4444-555555555555"
}
```

`status` is ON_TIME or LATE, server calculated. Android validates all echoed bindings and the verification contract before showing success. Unknown/invalid responses, timeout and 5xx do not count as success; preserve the original request for a bounded retry or ask Student to reload own history. Never issue a new event automatically after an ambiguous response.

## Errors and backend acceptance checklist

Use 401 invalid session; 403 wrong role/course/roster/proximity; 409 closed/version/already recorded/idempotency conflict; 410 expired/replayed exchange; 413 image too large; 422 invalid ticket/evidence/face/liveness; 429 rate limit; 503 verifier unavailable. Error bodies contain stable codes only, no sensitive details.

Before `enabled=true`, test role/own-data isolation, expired/tampered/wrong-session QR, live relay limitations, expired/exchanged nonce, logout/revocation, close-during-capture, missing roster, repeated/parallel submissions, idempotent lost-response retry, payload mismatch, fake client assertions, spoof/replayed/other-person evidence, verifier outage, proximity policy and audit rollback. Use isolated fixtures, never production accounts or biometric dumps. Android device camera/liveness/live-server tests remain deferred to the user and backend team.
