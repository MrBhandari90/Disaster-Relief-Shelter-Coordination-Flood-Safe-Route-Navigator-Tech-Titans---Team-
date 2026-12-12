# ResQ — Selective Feature Merge Progress

## Branch & Backup
- **Integration branch**: `integrate-part11` (branched from `main`, preserving uncommitted user edits).
- **Backup patch**: Saved in conversation scratch (`pre_merge.patch`).
- **Database safety**: Existing `backend/data/resq.db` preserved untouched; Room `sos.db` uses additive `MIGRATION_1_2` and `MIGRATION_2_3`.

---

## Completed Integration Stages

### Stage 1 — Backend Enhancements (`DONE`)
- **Modified**:
  - `backend/app/models/__init__.py` (`HazardSubmission`)
  - `backend/app/schemas.py` (`HazardCreate.observed_at`)
  - `backend/app/api/routes/hazards.py` (`Idempotency-Key` replay/409 handling, `observed_at` event note)
  - `backend/app/routing/service.py` (`to_shelter` checks `(beds_available(shelter) or 0) < (headcount or 1)`)
  - `backend/.gitignore` (`data/demo/`)
- **Added**: `backend/demo.py`, `backend/tests/test_hazard_idempotency.py`.
- **Verification**: `pytest backend/tests -q` -> **123 passed** (117 baseline + 6 idempotency tests).

### Stage 2 — Offline-First Data Layer, Room Migrations & Sync (`DONE`)
- **Added**:
  - `app/src/main/java/com/resq/emergency/data/offline/DeliveryPolicy.kt`
  - `app/src/main/java/com/resq/emergency/data/offline/OfflineCache.kt`
  - `app/src/main/java/com/resq/emergency/data/offline/HazardOutbox.kt`
  - `app/src/main/java/com/resq/emergency/data/assistant/ChatLocal.kt`
- **Modified**:
  - `app/src/main/java/com/resq/emergency/data/sos/SosLocal.kt` (Room v3, `MIGRATION_1_2`)
  - `app/src/main/java/com/resq/emergency/data/sos/SosRepository.kt` (`Mutex`, pinned token + `DeliveryPolicy`, WorkManager without internet constraint, `SosSendWorker` flushes `hazardOutbox`)
  - `app/src/main/java/com/resq/emergency/data/CurrentLocation.kt` (prefers `GPS_PROVIDER` when offline)
  - `app/src/main/java/com/resq/emergency/data/Api.kt` (preserved `toShelterRoute`; added `observedAt`, `meAs`, `verifiedHazards`, `onReachable`)
  - `app/src/main/java/com/resq/emergency/data/Repositories.kt` (preserved `RouteRepository.toShelter`; added `OfflineCache` support for auth, shelters, routes, verified hazards)
  - `app/src/main/java/com/resq/emergency/ResQApplication.kt` (`serverReachable`, Room migrations, `hazardOutbox`, `chat`, `sync()`)

### Stage 3 — Offline Emergency Assistant, Contacts & On-Device LLM (`DONE`)
- **Added**:
  - `app/src/main/assets/assistant/knowledge.json`
  - `app/src/main/assets/models/qwen2.5-0.5b-instruct-q4_k_m.gguf` (491,400,032 bytes, SHA-256 verified via `scripts/fetch_ai.py`) + `LICENSE-llama.cpp.txt`, `LICENSE-Qwen.txt`
  - `third_party/llama.cpp` (pinned tag `b13209`)
  - `app/src/main/cpp/CMakeLists.txt`, `app/src/main/cpp/llm.cpp` (JNI native inference library `resqllm`)
  - `app/src/main/java/com/resq/emergency/data/llm/LocalLlm.kt`
  - `app/src/main/java/com/resq/emergency/domain/assistant/*` (`AssistantEngine.kt`, `RuleBasedAssistantEngine.kt`, `Knowledge.kt`, `AnswerText.kt`, `MiniJson.kt`, `OfflineVoice.kt`)
  - `app/src/main/java/com/resq/emergency/core/ui/EmergencyContacts.kt`
  - `app/src/main/java/com/resq/emergency/presentation/assistant/AssistantViewModel.kt` (Part 11 `LocalLlm` streaming inference directly without keyword-triggered premade cards/prompt injection; reviewed guidance retained only as `ModelStatus.UNAVAILABLE` emergency fallback)
- **Modified**:
  - `app/build.gradle.kts` (`ndkVersion = "26.1.10909125"`, `abiFilters += "arm64-v8a"`, `externalNativeBuild` CMake, `noCompress += "gguf"`, `preBuild` model check)
  - `app/src/main/java/com/resq/emergency/presentation/assistant/AssistantScreen.kt` (text-only on-device AI chat with live token streaming, status indicator, Stop button, quick topics, Call 112, Open SOS, emergency contacts, clear history)
  - `app/src/main/java/com/resq/emergency/presentation/auth/AuthViewModel.kt` (offline sign-in fallback from cached user)
  - `app/src/main/java/com/resq/emergency/presentation/home/HomeScreen.kt` (`EmergencyContacts`)
  - `app/src/main/java/com/resq/emergency/presentation/profile/ProfileScreen.kt` (queued outbox notice)
  - `app/src/main/java/com/resq/emergency/presentation/sos/SosViewModel.kt` (`Outcome.PAUSED`)
  - `app/src/main/java/com/resq/emergency/presentation/hazards/HazardViewModel.kt` & `HazardReportScreen.kt` (offline outbox queue + retry + cached verified hazards)
  - `app/src/main/java/com/resq/emergency/presentation/shelters/Shelters.kt` (cache-first + stale warning)
  - `app/src/main/java/com/resq/emergency/navigation/ResQRoot.kt` (`Call112Button` when signed out)
  - `app/src/main/java/com/resq/emergency/navigation/ResQApp.kt` (status banner, 60s/connectivity `app.sync()`, user binding)

### Stage 4 — Map Offline Pack, Live Polling & Eligibility (`DONE`)
- **Added**: `app/src/main/java/com/resq/emergency/presentation/map/Eligibility.kt`, `OfflinePack.kt`.
- **Modified**:
  - `app/build.gradle.kts` (preserved `resqBaseUrl` + Release HTTPS enforcement; added `OFFLINE_MAPS` buildConfigField defaulting to `false`)
  - `app/src/main/java/com/resq/emergency/presentation/map/RouteViewModel.kt` (preserved `toShelter` + `lastShelterId`; added per-user `SavedRoute` cache, offline handling, `checkDestination`, `recalculate(cause)`)
  - `app/src/main/java/com/resq/emergency/presentation/map/MapScreen.kt` (preserved selected-shelter highlight & `"Get nearest & safest path"` flow; added `userId` binding, 30s shelter polling, `checkDestination`, stale/cached-route banners, `OfflinePackDialog`)
- **Verification**: `:app:assembleDebug --offline --no-daemon -PresqBaseUrl=https://example.com/` -> **BUILD SUCCESSFUL** (`app/build/outputs/apk/debug/app-debug.apk`).

### Stage 5 — Admin Dashboard & Verification Tools (`DONE`)
- **Added**: `dashboard/{index.html,package.json,package-lock.json,vite.config.js,src/main.jsx}`, `tools/{AssistantCheck.kt,DeliveryPolicyCheck.kt}`.
- **Modified**: `.gitignore`.
- **Verification**:
  - `dashboard`: `npm ci` + `npm run build` -> **built in 464ms** (`dist/`).
  - JVM `DeliveryPolicyCheck.kt`: **25 checks, 0 failures**.
  - JVM `AssistantCheck.kt`: **60 checks, 0 failures**.

---

## Remaining Tasks / Blockers
- Live on-device interactive testing of the Assistant AI inference, shelter tap-to-route, and dashboard in a browser.

