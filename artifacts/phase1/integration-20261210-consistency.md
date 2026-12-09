# Android feature / presentation reconciliation

Review scope: Android features merged locally into upgrade/iriaegis26t-main-sync-20261206 at5f8e36e6. Git app source is identical to the verified feature tree. No device/emulator/UI E2E or live-backend operation. This matrix separates implemented client behavior from unavailable server/device acceptance.

| Feature | Entry / common presentation | Behavior / dependency |
|---|---|---|
| Vietnamese assistant / smart search | Dashboard; existing protected targets | Offline intent/rule-based understanding and scoped search; not advertised as a new external generative-AI service |
| Group / supervised kiosk | Local course tools; shared FeatureUi toolbar/buttons and camera overlay | Candidate matching followed by mandatory individual liveness/anti-spoof; durable record before TTS; no static-photo bulk bypass |
| Classroom context | Course tools / online sessions; shared form styles | Teacher-device GPS/BSSID checks; not server proof of remote Student presence |
| Analytics / warnings | Online course sessions; common cards and real charts | Complete existing report pagination, actual denominators, adjustable advisory threshold, reviewed external email draft |
| Controlled exceptions | Local teacher-device course tools; protected shared forms | Photo/reason/review and transactional audit; no cross-phone Student request API |
| PDF reports | Course tools / session screen; shared form and protected SAF export | Local and existing online data; chart/table/data-checksum QR plus separate final-file hash; not institutional signing |
| Dynamic QR | Staff OPEN session / own-account Student entry; shared FeatureUi | Android flow implemented and fail-closed; proposed four-route API and independent verifier MISSING on server |
| Smart Schedule | Dashboard and menu; same typography/buttons | Assigned classes, Vietnam timezone, semesters/overnight, existing attendance navigation; opt-in best-effort alerts, no auto-close |
| Sync Center | Dashboard and menu; same cards/buttons/status | Actual server-account queue/network/history/manual work and authorized overlap review; version-aware conflict merge MISSING |

All new non-camera screens use existing FeatureUi and AppTheme/StudentDetail Light theme tokens; camera preview/overlay is intentionally specialized. Complete Dark Mode is not implemented. Legacy/native/AppCompat dialogs and 320dp/large-font rendering have existing native-graphics headless presentation tests; device visual/TalkBack acceptance remains NOT RUN.

Important cross-mode boundary: Local group/kiosk write daily attendance, while online sessions have explicit session results. These are not automatically reconciled by Sync Center. Online face check-in fails when offline rather than fabricating queued success. A real offline-to-online outbox demonstration can use an authorized existing Student profile edit in server mode; new online Student registration remains network-dependent. USER-DEVICE-TEST.md now states this accurately. This review does not approve automatic daily-to-session mapping or claim every attendance flow works offline.

Static manifest inventory: integration-20261210-activity-inventory.json. Whole1056 premerge tests apply through identical merged app source; postmerge affected51 scheduler/navigation/native-presentation tests, build and lint are recorded separately in integration-20261210-checkpoint.md and -post-summary.json (completed PASS:51 overlapping cases, assembleDebug/lintDebug,0 lint errors/684 warnings). Three fresh postmerge synthetic images were inspected; current531 raw source hashes remained unchanged after verification. No PASS is inferred solely from the table or source review.
