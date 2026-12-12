# ResQ — Real-Time Dynamic Hazard-Aware Routing Progress

- [x] Stage 1: Backend STRtree spatial index, route `segment_ids`, FastAPI WebSocket `/api/v1/hazards/ws`, real-time hazard event publishing
- [x] Stage 2: Android OkHttp WebSocket client with exponential backoff, REST fallback, same-shelter dynamic recalculation & alternative shelter search
- [x] Stage 3: Map visualization (gray dashed previous route, route status banners, preserved viewport/markers)
- [x] Stage 4: Full backend tests, end-to-end admin-confirm -> WebSocket -> recalculation latency benchmark & Android APK verification

## Modified / Created Files
- `backend/requirements.txt` (`websockets==17.4`)
- `backend/app/routing/graph.py` (`shapely.STRtree` spatial index for `segment_distances`)
- `backend/app/routing/engine.py` (`Path.segments_used`)
- `backend/app/routing/db_hazards.py` (`segments_for_report`)
- `backend/app/routing/service.py` (blocked segment invariant check & `RouteOut.segment_ids`)
- `backend/app/schemas.py` (`RouteOut.segment_ids`)
- `backend/app/services/hazard_events.py` (`HazardEventHub`)
- `backend/app/main.py`, `backend/app/api/routes/hazards.py` (`/api/v1/hazards/ws`, `/resolve`, real-time broadcast)
- `backend/tests/test_realtime_dynamic_routing.py`
- `app/src/main/java/com/resq/emergency/data/Api.kt` (`Route.segmentIds`, `RouteSafety.hazardPenaltiesApplied`, isolated `/routes/` & `/hazards/revision` health guard)
- `app/src/main/java/com/resq/emergency/data/HazardWebSocketClient.kt`
- `app/src/main/java/com/resq/emergency/ResQApplication.kt` (`hazardStream`)
- `app/src/main/java/com/resq/emergency/presentation/hazards/HazardViewModel.kt` (`onRealtimeEvent`)
- `app/src/main/java/com/resq/emergency/presentation/map/MapLayers.kt` (`showPreviousRoute`)
- `app/src/main/java/com/resq/emergency/presentation/map/RouteViewModel.kt` (WebSocket intersection, sequence-guarded same-shelter rerouting, alternative shelter search, REST fallback)
- `app/src/main/java/com/resq/emergency/presentation/map/RouteSummary.kt`
- `app/src/main/java/com/resq/emergency/presentation/map/MapScreen.kt`

## Measured Test & Benchmark Results
- **Full backend pytest suite:** `137 passed` in `73.69s`.
- **Real Hubballi 27.2 MB OSM graph multi-hazard WebSocket + Dijkstra/A* benchmark:**
  - Initial shortest path: `2822.9 m`
  - Confirmed hazard #1 (`1381491999-7874090647:124024570`): rerouted to same shelter at `3304.2 m` in **`49.3 ms`**
  - Confirmed hazard #2 (`3316123624-3316123656:324941693`): rerouted to same shelter at `3313.5 m` in **`50.2 ms`**
  - Resolved both hazards: original `2822.9 m` route restored in **`62.0 ms`**
- **Cloudflare Tunnel live WebSocket + REST verification:**
  - `wss://introduced-actions-confidence-mention.trycloudflare.com/api/v1/hazards/ws` connected with `CONNECTED` event in `501.7 ms`, `ping -> PONG` in **`47.2 ms`**.
- **Android APK (`:app:installDebug`):** Built cleanly and installed on `Infinix X6870 - 16`, launched with 0 `AndroidRuntime:E` errors.
