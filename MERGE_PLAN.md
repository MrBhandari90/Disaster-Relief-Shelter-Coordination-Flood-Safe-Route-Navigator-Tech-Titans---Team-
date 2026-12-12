# ResQ — Selective Feature Merge Plan

## Baseline & Backup
- **Primary Project**: `C:\Users\Asus\Downloads\ResQ-part7\ResQ` (Parts 1–7 + user's HTTPS/cleartext debug build config + selected-shelter map routing).
- **Reference ZIP**: `ResQ-part11.zip` extracted to scratch outside the primary workspace.
- **Git Branch & Backup**: Created dedicated branch `integrate-part11` from `main` (preserving all uncommitted user modifications); backup diff saved in conversation scratch (`pre_merge.patch`).
- **Baseline Verification**:
  - Backend: `backend\.venv\Scripts\python.exe -m pytest backend\tests -q` -> **117 passed**.
  - Android: `:app:assembleDebug --offline --no-daemon -PresqBaseUrl=https://example.com/` -> **BUILD SUCCESSFUL**.

---

## Feature Comparison & Classification

### 1. Selected-Shelter Routing on Map (`to-shelter/{shelterId}` + UI)
- **Classification**: `EXISTING` (Primary-only enhancement; preserve)
- **Availability**: Implemented in Primary; absent in Reference ZIP.
- **Files**: `app/.../core/ui/Components.kt`, `data/Api.kt`, `data/Repositories.kt`, `presentation/map/MapLayers.kt`, `MapScreen.kt`, `RouteViewModel.kt`.
- **Dependencies**: Existing Retrofit, MapLibre, Compose.
- **Complexity**: N/A (preserve during merge).
- **Conflicts**: ZIP's `MapScreen.kt`, `RouteViewModel.kt`, `Repositories.kt`, `Api.kt`, `MapLayers.kt`, `Components.kt` omit selected-shelter routing.
- **Approach**: Keep Primary's `toShelter` API/repository methods, `RouteViewModel` `shelterId` support, `showSelectedShelters` highlight layer, and `"Get nearest & safest path"` card button while layering ZIP's offline route cache and eligibility checks on top.

### 2. Build HTTPS Policy & Debug Cleartext Support
- **Classification**: `EXISTING` (Primary user modification; preserve)
- **Availability**: Primary `app/build.gradle.kts` requires `resqBaseUrl` (HTTPS enforced on Release, HTTP allowed on Debug) and `app/src/debug/AndroidManifest.xml` sets `usesCleartextTraffic="true"`. ZIP defaults to `http://10.0.2.2:8000/` without Release HTTPS enforcement.
- **Files**: `app/build.gradle.kts`, `app/src/debug/AndroidManifest.xml`, `backend/.env`.
- **Approach**: Preserve Primary's `resqBaseUrl` / HTTPS Release check and debug manifest; only add `OFFLINE_MAPS` (`resqOfflineMaps` property, defaulting to `false`) from ZIP.

### 3. Core Auth, Shelters, Hazards, SOS, MapLibre Map, Nearest-Shelter Routing
- **Classification**: `EXISTING`
- **Availability**: Implemented in both projects.
- **Approach**: Preserve existing working implementations; extend only where PARTIAL/NEW capabilities exist.

### 4. Backend Hazard Idempotency & `observed_at` Metadata
- **Classification**: `NEW` (Part 8 Backend)
- **Availability**: Reference ZIP only.
- **Files**: `backend/app/models/__init__.py` (`HazardSubmission`), `backend/app/schemas.py` (`HazardCreate.observed_at`), `backend/app/api/routes/hazards.py`, `backend/tests/test_hazard_idempotency.py`.
- **Dependencies**: Existing FastAPI/SQLAlchemy (no new packages).
- **Complexity**: Low.
- **Conflicts**: None. `Idempotency-Key` and `observed_at` are optional; `create_all` adds `hazard_submissions` without altering existing tables/rows.
- **Approach**: Port `HazardSubmission`, `observed_at`, idempotent `POST /hazards` replay logic, and `test_hazard_idempotency.py`.

### 5. Backend `to_shelter` Capacity Guard & Synthetic Demo Script
- **Classification**: `PARTIAL` / `NEW` (Part 10 Backend)
- **Availability**: Reference ZIP updates `backend/app/routing/service.py` (`to_shelter` requires `(beds_available(shelter) or 0) >= (headcount or 1)`) and adds `backend/demo.py`.
- **Files**: `backend/app/routing/service.py`, `backend/demo.py`.
- **Dependencies**: Existing Python stack.
- **Complexity**: Low.
- **Conflicts**: None (verified all existing `test_routing.py` cases remain compatible and `resq.db` shelters have positive bed counts; `demo.py` writes only to `backend/data/demo/`).
- **Approach**: Apply `service.py` check and add `backend/demo.py`.

### 6. Offline-First Storage, Outbox & Connectivity Sync
- **Classification**: `PARTIAL` (Part 8 Android)
- **Availability**: Primary has Room `sos.db` v1 (`SosEntity` only), file-based `shelters.json`, and unused `AndroidConnectivityRepository`. ZIP adds `OfflineCache`, `HazardOutbox`, `DeliveryPolicy`, `MIGRATION_1_2`, pinned-token outbox delivery, `serverReachable` tracking, `App.sync()`, offline sign-in fallback, cached verified hazards, cached last route, `CurrentLocation` offline GPS preference, and connectivity/pending-count banner.
- **Files**: `data/offline/DeliveryPolicy.kt`, `data/offline/OfflineCache.kt`, `data/offline/HazardOutbox.kt`, `data/sos/SosLocal.kt`, `data/sos/SosRepository.kt`, `data/Api.kt`, `data/Repositories.kt`, `data/CurrentLocation.kt`, `ResQApplication.kt`, `navigation/ResQApp.kt`, `presentation/auth/AuthViewModel.kt`, `presentation/hazards/*`, `presentation/shelters/Shelters.kt`, `presentation/sos/SosViewModel.kt`, `presentation/profile/ProfileScreen.kt`, `presentation/map/RouteViewModel.kt`, `presentation/map/MapScreen.kt`, `tools/DeliveryPolicyCheck.kt`.
- **Dependencies**: Existing Room 2.6.1, KSP, WorkManager 2.9.1, Gson, Retrofit, OkHttp.
- **Complexity**: High.
- **Conflicts**:
  - `RouteRepository` / `RouteViewModel` / `MapScreen` must retain Primary's selected-shelter routing (`toShelter`, `lastShelterId`, `"Get nearest & safest path"`).
  - `SosDatabase` in ZIP is v3 (includes `ChatEntity` from Part 9); `MIGRATION_1_2` and `MIGRATION_2_3` must be added together without destroying existing `sos.db` rows.
  - `SheltersViewModel` in ZIP replaces paginated `load()` with `cached()` + `refreshAll()`; note all existing shelter card rendering is preserved.
- **Approach**: Port `data/offline/*`, update `Api.kt` + `Repositories.kt` + `SosLocal.kt` + `SosRepository.kt` + `CurrentLocation.kt` + `ResQApplication.kt` + `ResQApp.kt` and presentation ViewModels/screens while preserving Primary's `toShelter` flow.

### 7. Emergency Contacts & Call 112 Shortcuts
- **Classification**: `NEW` (Part 8 Android)
- **Availability**: Reference ZIP only.
- **Files**: `core/ui/EmergencyContacts.kt`, `navigation/ResQRoot.kt`, `presentation/home/HomeScreen.kt`.
- **Dependencies**: None (standard Android `Intent.ACTION_DIAL`).
- **Complexity**: Low.
- **Conflicts**: None.
- **Approach**: Add `EmergencyContacts.kt` and integrate `Call112Button()` on signed-out root and `EmergencyContacts()` on `HomeScreen`.

### 8. Offline Map Pack Download Dialog
- **Classification**: `NEW` (Part 8 Android)
- **Availability**: Reference ZIP only.
- **Files**: `presentation/map/OfflinePack.kt`, `app/build.gradle.kts` (`BuildConfig.OFFLINE_MAPS`), `presentation/map/MapScreen.kt`.
- **Dependencies**: Existing MapLibre SDK (`org.maplibre.android.offline.*`).
- **Complexity**: Low.
- **Conflicts**: None (disabled by default unless `-PresqOfflineMaps=true` and non-OSM tile host).
- **Approach**: Add `OFFLINE_MAPS` build config field (default `false`), `OfflinePack.kt`, and dialog trigger in `MapScreen.kt`.

### 9. Live Shelter Polling & Destination Eligibility Re-Routing
- **Classification**: `PARTIAL` (Part 10 Android)
- **Availability**: Reference ZIP only.
- **Files**: `presentation/map/Eligibility.kt`, `presentation/map/RouteViewModel.kt`, `presentation/map/MapScreen.kt`.
- **Dependencies**: None.
- **Complexity**: Low.
- **Conflicts**: Must work cleanly when routing either to nearest shelter or to a user-selected shelter (`lastShelterId`).
- **Approach**: Port `Eligibility.kt` (`destinationEligible`), 30 s `viewModel.refresh()` poll in `MapScreen`, and `checkDestination` / `recalculate(cause)` in `RouteViewModel`.

### 10. Offline Emergency Guidance Assistant & Local Chat History
- **Classification**: `NEW` (Part 9 Android)
- **Availability**: Reference ZIP only (`domain/assistant/*`, `assets/assistant/knowledge.json`, `data/assistant/ChatLocal.kt`, `presentation/assistant/*`).
- **Files**: `assets/assistant/knowledge.json`, `domain/assistant/{AssistantEngine,RuleBasedAssistantEngine,Knowledge,AnswerText,MiniJson}.kt`, `data/assistant/ChatLocal.kt`, `presentation/assistant/{AssistantViewModel,AssistantScreen}.kt`, `navigation/ResQApp.kt`, `tools/AssistantCheck.kt`.
- **Dependencies**: Existing Room + Compose.
- **Complexity**: Medium.
- **Conflicts**:
  - ZIP's `AssistantViewModel.kt` and `AssistantScreen.kt` were overwritten by incomplete Part 11 LLM code (`LocalLlm`), whereas Part 9's `RuleBasedAssistantEngine` + `AnswerText` is complete and honestly labelled `"Offline guidance (fixed rules, not AI-generated)"`.
  - Voice/TTS (`OfflineVoice.kt`, manifest TTS comment) is excluded from UI per text-only requirement ("Text input and text output only. No audio, microphone or voice generation.").
- **Approach**: Integrate Part 9's `domain/assistant/*` (without TTS UI), `knowledge.json`, `ChatLocal.kt` (`MIGRATION_2_3`), and wire `AssistantViewModel` + `AssistantScreen` directly to `RuleBasedAssistantEngine` + `ChatHistory` with clear `"Offline guidance (fixed rules, not AI-generated)"` labelling, quick topics, Call 112, Open SOS, and Emergency Contacts.

### 11. On-Device LLM Inference (`llama.cpp` + Qwen 2.5 0.5B GGUF)
- **Classification**: `INCOMPLETE` (Deferred)
- **Availability**: Partial scaffolding in Reference ZIP (`app/src/main/cpp/CMakeLists.txt`, `llm.cpp`, `data/llm/LocalLlm.kt`, `scripts/fetch_ai.py`, `app/build.gradle.kts` `externalNativeBuild` + `preBuild` `.gguf` guard).
- **Missing / Non-Functional Pieces**:
  1. `third_party/llama.cpp` source repository is absent from the ZIP.
  2. `app/src/main/assets/models/qwen2.5-0.5b-instruct-q4_k_m.gguf` model file (>100 MB) is absent from the ZIP.
  3. Local Android SDK (`C:\Android\Sdk`) has no NDK and no CMake installed (`externalNativeBuild` would fail the Android build).
  4. ZIP's own `DEVELOPMENT_PROGRESS.md` states: `Part 11 (on-device LLM) - code written, NOT working yet ... No model, no APK, no inference.`
- **Approach**: Defer integration and do not break the Android build or present rule-based guidance as AI. Document clearly in `MERGE_PROGRESS.md` and final report.

### 12. Admin Web Dashboard (`dashboard/`)
- **Classification**: `NEW` (Part 10 Web)
- **Availability**: Reference ZIP has complete React 18 + Vite 5 dashboard; Primary has only `dashboard/README.md`.
- **Files**: `dashboard/index.html`, `dashboard/package.json`, `dashboard/package-lock.json`, `dashboard/vite.config.js`, `dashboard/src/main.jsx`.
- **Dependencies**: Node.js + npm (`react`, `react-dom`, `vite`).
- **Complexity**: Low.
- **Conflicts**: None (keep existing `dashboard/README.md`).
- **Approach**: Copy dashboard files and verify build (`npm install` / `npm run build`).

### 13. Documentation & Ignore Rules
- **Classification**: `PARTIAL`
- **Files**: `.gitignore`, `backend/.gitignore`, `README.md`, `PROJECT_ARCHITECTURE.md`.
- **Approach**: Merge non-destructive `.gitignore` entries and keep documentation accurate.

---

## Incremental Integration Order
1. **Stage 1 — Backend Enhancements**: Hazard idempotency (`HazardSubmission`, `observed_at`, `hazards.py`), `to_shelter` bed guard (`service.py`), `demo.py`, `test_hazard_idempotency.py`. Verify `pytest`.
2. **Stage 2 — Offline-First Data Layer, Room Migrations & Sync**: `DeliveryPolicy.kt`, `OfflineCache.kt`, `HazardOutbox.kt`, `ChatLocal.kt`, `SosLocal.kt` (`v3` + `MIGRATION_1_2` + `MIGRATION_2_3`), `Api.kt`, `Repositories.kt`, `CurrentLocation.kt`, `SosRepository.kt`, `ResQApplication.kt`.
3. **Stage 3 — Offline Assistant, Contacts & Screen Integration**: `knowledge.json`, `domain/assistant/*`, `AssistantViewModel.kt`, `AssistantScreen.kt`, `EmergencyContacts.kt`, `ResQRoot.kt`, `ResQApp.kt`, `AuthViewModel.kt`, `HomeScreen.kt`, `ProfileScreen.kt`, `SosViewModel.kt`, `HazardViewModel.kt`, `HazardReportScreen.kt`, `Shelters.kt`.
4. **Stage 4 — Map Offline Pack, Live Shelter Polling & Eligibility (preserving Selected-Shelter Routing)**: `app/build.gradle.kts` (`OFFLINE_MAPS` flag only), `OfflinePack.kt`, `Eligibility.kt`, `RouteViewModel.kt`, `MapScreen.kt`. Verify Android `:app:assembleDebug` + backend `pytest`.
5. **Stage 5 — Admin Dashboard & Tools**: `dashboard/*`, `tools/*`, `.gitignore`. Verify `dashboard` build (`npm run build`) and run full verification.

