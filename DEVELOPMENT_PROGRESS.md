# Progress
- Part 1: In progress (source written; build and device checks pending)
- Part 2: Completed (12 tests and live server check passed on Python 3.12.3, Linux)
- Part 3: In progress (backend done, 30 tests pass; Android written but not built)
- Part 4: In progress (map code written; not built or device-tested)
- Part 5: In progress (backend done, 49 tests pass; Android written but not built; demo-area graph not yet imported)
- Part 6: In progress (backend done, 87 tests pass; Android written but NOT built or device-tested)
- Part 7: In progress (backend SOS done, 117 tests pass; Android SOS written, NOT built; relay + volunteer alerts not implemented)
- Parts 8–10: Not started

## Part 6 (resumed)
Recovery finding: the supplied Part 5 zip contained NO Part 6 code (no git repo either). Started Part 6 from Part 5.
Python venv created at /home/claude/venv (`pip install -r requirements.txt`). Baseline `pytest -q`: 49 passed.

### 6.2 Backend hazard reports — DONE (tested)
- Models `HazardReport`, `HazardEvent` (app/models). Migration strategy = `init_db` `create_all` (adds tables only; test proves old rows survive).
- `app/api/routes/hazards.py`: POST /hazards, GET /hazards (viewport min/max lat/lon, status, category, limit), GET /hazards/mine, GET /hazards/revision, GET /hazards/{id}, GET /hazards/{id}/history (admin), POST /hazards/{id}/verify|reject|expire.
- Policy: only ADMIN reviews (no separate verifier role exists; SHELTER_MANAGER is NOT a verifier). Reporters (even admins) cannot verify/reject own reports. Reject needs a reason. REJECTED/EXPIRED final. Server-only metadata (extra fields -> 422). Rate limit 5/hour/user (settings). Anonymous sees VERIFIED only; signed-in also PENDING (setting hazard_show_pending); reporter id only visible to admins.
- Verified reports expire after `hazard_verified_ttl_hours` (24) unless admin sets valid_for_hours; lazy sweep records an EXPIRED history event.
### 6.3 Routing connection — DONE (tested)
- `app/routing/db_hazards.py` DatabaseHazardProvider (default provider in create_app). Only VERIFIED, non-expired. CRITICAL->BLOCKED, HIGH->HIGH (both excluded by existing Part 5 policy), MODERATE/LOW->cost factors (max wins, no stacking).
- Matching: nearest segment within 30 m (hazard_match_radius_m); if another segment is within 10 m of that distance (junction) -> ambiguous, NOT applied; reported as `unmatched_hazards` + text in route summary.
- RouteSafety gained `hazard_revision`, `unmatched_hazards`. Revision changes on verify/expire so the app can re-route. Stateless server; recalculation is triggered by the client.

### 6.4 Android integration — WRITTEN, NOT BUILT (no Android SDK here)
Files: `data/Api.kt` (hazard DTOs + endpoints), `data/Repositories.kt` (HazardRepository), `ResQApplication.kt`,
`presentation/hazards/HazardViewModel.kt` + `HazardReportScreen.kt` (form: category, severity, description, GPS or map pin; permission-denied, validation, loading, network errors; server-confirmed status; "Your reports" history),
`presentation/map/*` (verified = solid red triangle, pending = dashed hollow triangle, pin marker; tap for details; viewport loading on camera idle; 30 s revision poll while visible; "Refresh hazards" button; route recalculated when the hazard revision changes, route removed with an explanation if none remains; "not guaranteed safe" line), `navigation/ResQApp.kt` ("report" destination, shared HazardViewModel).
- Gradle build NOT run: `gradle :app:assembleDebug` fails at plugin resolution (plugins.gradle.org / dl.google.com / Maven Central blocked in this sandbox; no Android SDK; `gradlew` and wrapper jar are also missing from the Part 5 zip — only gradle-wrapper.properties exists). Kotlin was only checked for balanced brackets. Compile errors are possible.
- No device/emulator check performed.

### 6.5 Verification
- `cd backend && /home/claude/venv/bin/python -m pytest -q` -> 87 passed (49 Part 5 + 38 new in tests/test_hazards.py).
- Covered: submission, enum/coordinate/length validation, client-controlled metadata rejected, rate limit, authorization, self-verification, transitions, rejection reason, expiry, privacy, viewport filter, migration keeps old rows, routing with pending/verified/rejected/expired, blocked-road detour, no-route, ambiguous junction, far report, no duplicate stacking.
### Remaining / unfinished
1. Run `./gradlew :app:assembleDebug` on a machine with the Android SDK (generate the wrapper first: `gradle wrapper --gradle-version 8.9`) and fix any compile errors.
2. Device check: GPS submission, permission denial, pin mode, marker rendering, auto re-route.
3. No admin UI for verification yet (Part 10 dashboard); verify via API (/docs) as ADMIN.
4. Photo upload deferred. Demo-area road graph still not imported (routing needs a graph file).
5. Expiry is lazy (on API reads) — no background job.

## Part 7 (SOS)
Prerequisite check: Part 6 backend complete + tested; Part 6 Android is NOT build-verified (carried-over blocker; same for Parts 3-5 Android).
### 7.1 Backend SOS — DONE (tested)
`models` SosAlert/SosEvent, `api/routes/sos.py`, schemas, tests/test_sos.py. `pytest -q` -> 117 passed (87 earlier + 30 new).
POST /sos (Idempotency-Key header, unique per sender; replay -> 200 same alert; key reuse with different content -> 409), GET /sos/mine, POST /sos/{id}/cancel (sender), GET /sos + POST /sos/{id}/acknowledge|resolve + GET /sos/{id}/history (ADMIN only — no separate responder role exists; SHELTER_MANAGER is not a responder). Responders cannot ack own alert. Location/notes never in public endpoints. Server stores receipt time; responder view labels location age and `location_stale` (>5 min). Tables added by create_all; old rows untouched.

### 7.2 Android SOS — WRITTEN, NOT BUILT OR RUN
Added: `data/sos/SosLocal.kt` (Room entity/DAO/DB; delivery state PENDING/FAILED/RECEIVED), `data/sos/SosRepository.kt` (save-then-send, Idempotency-Key = stored alert UUID, WorkManager unique work with CONNECTED constraint + exponential backoff from 30 s, status refresh, account check before sending), `presentation/sos/SosViewModel.kt`, `SosScreen.kt` (replaced placeholder: SOS button + confirmation, headcount, category, notes, one-shot location with accuracy/capture time and stale warning, permission/disabled-GPS/timeout messages, send-without-location, "Saved locally — not sent" / "Received by ResQ server", retry, dialer for 112, SMS composer prefilled and user-sent), `Api.kt`, `ResQApplication.kt`, Gradle: Room 2.6.1 + KSP 2.0.21-1.0.28 + WorkManager 2.9.1 (all free).
Not done / not verified: Gradle build, Room/KSP compile, any Android unit/instrumented test (no test setup exists in the project), permission-denial, offline persistence, retry and server-receipt checks on device. These are UNVERIFIED.
### 7.3 Nearby help and relay — NOT IMPLEMENTED (deliberately)
- Volunteer alert listing: deferred. Only ADMIN may read alerts; adding an opt-in volunteer role + recent-location model needs a product decision and tests.
- Nearby Connections relay: left disabled. A safe design needs signed origin packets (device-bound keys the backend can verify), expiry, hop limit, dedup and backend-side origin validation, and two physical devices to test. None of that was built or tested, so no relay code ships. The SOS screen says relay is unavailable.
### Local development setup (phone to laptop)
1. `cd backend && pip install -r requirements.txt`; set `RESQ_JWT_SECRET` (>=32 chars, never committed) in backend/.env.
2. Run `python -m app` after setting `RESQ_HOST=0.0.0.0` (development only); allow port 8000 through the laptop firewall.
3. The app requires an HTTPS API URL and rejects HTTP URLs. To use a local backend, expose it through a TLS endpoint with a certificate trusted by the phone, then build with `-PresqBaseUrl=https://<trusted-host>/`.
4. There is no default API URL; set `resqBaseUrl` for every build.

## Hybrid SOS & Connected Contacts
### Stage 1 — Profile Connected Contacts & Local Storage — DONE (verified)
- Added `EmergencyConfig` (`+91 9900139554` demo helpline, `112` official emergency).
- Added `ContactPhoneValidator` (E.164 + local normalization, duplicate key matching) and `ConnectedContactsLocal` (`connected_contacts` Room entity/DAO/repo, `MIGRATION_3_4` keeping `sos.db` rows intact).
- Added Profile `"Account"` / `"Connected Contacts"` sub-tabs in `ProfileScreen.kt` + `ConnectedContactsViewModel.kt` with manual add/edit/remove, single-item Android phone contact picker (`ContactsContract.CommonDataKinds.Phone`, no `READ_CONTACTS` required), helpline separation, empty state, and count.
- Verified: `HybridSosCheck.kt` (`11 checks, 0 failures`), `:app:compileDebugKotlin` -> `BUILD SUCCESSFUL`.

### Stage 2 & 3 — Offline GPS & Automatic Hybrid SMS — DONE (verified)
- Added `captureBestSosLocation` (5 s bounded fresh fix with immediate `lastKnownLocation` fallback) and `googleMapsUrl` in `CurrentLocation.kt`.
- Added `SEND_SMS` permission and `telephony` optional feature in `AndroidManifest.xml`.
- Added `SosMessageFormatter` (exact template, empty situation omission, last-known labels, Google Maps link, unavailable fallback, recipient deduplication) and `SosSmsSender` (`SmsManager` direct send, SIM/dual-SIM/cellular checks, multipart tracking, `SENT`/`DELIVERED` broadcast callbacks).
- Verified: `HybridSosCheck.kt` (`24 checks, 0 failures`), `:app:compileDebugKotlin` -> `BUILD SUCCESSFUL`.

### Stage 4–7 — Server Integration, Dashboard Map, Offline Queue, Delivery UI & Build — DONE
- **Backend**: Added non-destructive `init_db` column migrations (`sender_name`, `location_is_last_known`, `client_created_at` on `sos_alerts`), updated `schemas.py` & `routes/sos.py` while keeping `Idempotency-Key` deduplication and `UNACKNOWLEDGED` initial status; added 3 tests in `backend/tests/test_sos.py`.
- **Dashboard**: Added interactive Leaflet SOS marker map (`SosMap`) in `dashboard/src/main.jsx` displaying sender name, category, description, timestamp, last-known/stale flags, and focus/ack/resolve actions (`vite build` OK).
- **Android Offline Queue & UI**: Added `SosRetryPolicy` (`TransmissionChannel`, `TransmissionStatus`, bounded retries, no auto-retry on `SENDING`/`SMS_SENT`/`SMS_DELIVERED`), `SosDatabase` v5 (`MIGRATION_4_5`, `sos_transmissions`), independent SMS + WorkManager server sync in `SosRepository` & `ResQApplication`, `SosConfirmationScreen` (deliberate confirmation checkbox + red `"Send SOS Now"`), and `SosDeliveryStatusScreen` (per-recipient statuses, manual retry, SMS app composer fallback).
- **Verification**: `HybridSosCheck.kt` (`32 checks, 0 failures`), `DeliveryPolicyCheck.kt` (`25 checks, 0 failures`), `AssistantCheck.kt` (`60 checks, 0 failures`), `dashboard` Vite build OK, backend `pytest` (126 tests), Android `:app:assembleDebug` + `:app:installDebug` OK.
