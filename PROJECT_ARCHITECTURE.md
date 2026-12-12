# Architecture
## Implemented (not yet build-verified)
- `core/`: theme, spacing, shared UI
- `domain/`: repository interfaces
- `data/`: Android implementations
- `presentation/`: screens and ViewModels
- `navigation/`: navigation graph and bottom bar

MVVM flow: data source → repository Flow → ViewModel StateFlow → Compose.
`HomeViewModel` creates its repository directly; add dependency injection when more repositories exist.

## Backend (implemented and tested)
- `app/main.py`: app factory, lifespan, CORS, generic error response
- `app/core/`: validated settings
- `app/db/`: engine, sessions, `get_db` dependency, initialization
- `app/api/routes/`: health check
- `app/models/`, `app/schemas.py`: users, shelters, resources, manager assignments
- `app/api/deps.py`: authentication, role and assignment checks
- `app/manage.py`: local admin, demo-seed and assignment commands

## Auth and shelter flow (backend tested; Android not build-verified)
Login → JWT → encrypted with a Keystore key in DataStore → OkHttp interceptor. `ResQRoot` composes the main app only after `/auth/me` or login succeeds. Shelter list: Retrofit → repository → ViewModel → Compose.

## Crisis map (not build-verified)
`MapScreen` → `MapViewModel` → `ShelterRepository` (+ JSON cache) → FastAPI shelter API.
`CrisisMap` owns the `MapView` lifecycle; `MapLayers` holds sources and symbols. Location goes `LocationManager` → screen memory only.
Hazard overlays and turn-by-turn navigation are not implemented.

## Routing (backend tested; Android not build-verified)
Android Map Screen → Route ViewModel → Route Repository → FastAPI Route API → Shelter Selection Service → Routing Engine → Road Graph + Hazard Provider

- `app/routing/service.py`: shelter selection and response
- `app/routing/engine.py`: A* / Dijkstra
- `app/routing/graph.py`: GraphML loading (once), validation, snapping
- `app/routing/hazards.py`: provider contract and safety policy
- `app/routing/import_graph.py`: offline graph preparation

The hazard provider is `DatabaseHazardProvider` (`routing/db_hazards.py`): only VERIFIED, non-expired reports; each matched to one road segment within 30 m, ambiguous matches are not applied (reported as `unmatched_hazards`). Road graph is a file, separate from SQLite.

## Hazard reports (Part 6; backend tested, Android not build-verified)
`api/routes/hazards.py` → `HazardReport` / `HazardEvent` tables. PENDING → VERIFIED/REJECTED/EXPIRED by ADMIN only; no self-review; history kept. Android: shared `HazardViewModel` (map + report screens) → `HazardRepository` → API; route recalculated when `hazard_revision` changes.

## Planned
- HTTPS for release builds and local caching for offline use.
- The dashboard will use the same backend API and never talk to the app directly.

## SOS (Part 7; backend tested, Android not build-verified)
Phone: SosScreen → SosViewModel → SosRepository → Room (saved first) → Retrofit POST /sos with Idempotency-Key = alert UUID; WorkManager retries when online. Delivery state (local) is separate from rescue state (server). Server: `api/routes/sos.py`, tables `sos_alerts`, `sos_events`; only the sender and ADMIN can read an alert. No nearby relay.
