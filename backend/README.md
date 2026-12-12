# ResQ backend
FastAPI + SQLite with authentication and shelter management. Local development only, not production-ready.

Requires Python 3.11+ (verified on 3.12.3, Linux; 3.11 not tried since routing was added). Run all commands from `backend/`.

## Setup
macOS/Linux:
```bash
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env    # then set RESQ_JWT_SECRET
```
Windows PowerShell:
```powershell
py -3 -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
Copy-Item .env.example .env    # then set RESQ_JWT_SECRET
```
If activation is blocked: `Set-ExecutionPolicy -Scope Process RemoteSigned`.

## Configuration
Settings come from `RESQ_*` environment variables, then `.env`, then defaults. See `.env.example`.

## Database
SQLite at `backend/data/resq.db`. The directory and file are created at startup. Tables are created with `create_all`; there is no migration tool, so later column changes need one (or a reset of the dev database).

## Run and test
```
python -m app     # uses RESQ_HOST and RESQ_PORT
pytest
```
Tests use temporary databases and need no internet.

## Environment variables added for authentication
- `RESQ_JWT_SECRET` (required, 32+ characters): `python -c "import secrets; print(secrets.token_urlsafe(48))"`
- `RESQ_ACCESS_TOKEN_MINUTES` (default 60, max 1440)

## Data model
`users`; `shelters` (status author and time, `resource_version`, `is_demo`); `shelter_resources` (one row per shelter and type: beds, food, medical; a missing row means "not reported", not zero); `shelter_managers` (assignment pairs).

## Endpoints (prefix `/api/v1`)
| Endpoint | Access |
|---|---|
| `POST /auth/register`, `POST /auth/login` | public |
| `GET /auth/me`, `POST /auth/logout` | signed in |
| `GET /shelters?page=&page_size=&is_open=`, `GET /shelters/{id}` | public |
| `POST /shelters` | admin |
| `PATCH /shelters/{id}` | admin; assigned manager (description, contact_phone only) |
| `PATCH /shelters/{id}/status`, `/resources` | admin or assigned manager |
| `GET /health` | public |

`/resources` needs `expected_version` (the shelter's `resource_version`); a stale value returns 409.

## Road graph and routing

Map tiles are only pictures; routing needs a separate road graph. None is included in the repository, and none is ever generated or substituted.

### Prepare the graph
Run from `backend/`. Pick a small area (each side at most 0.25 degrees). This example covers central Vijayawada; replace it with your demo area.
```
python -m app.routing.import_graph --bbox 80.61 16.49 80.66 16.53
```
`--bbox` is `WEST SOUTH EAST NORTH` and needs internet (OpenStreetMap Overpass API). Without internet on this machine, obtain an `.osm` XML extract elsewhere (for example the Export button on openstreetmap.org for a small area) and run:
```
python -m app.routing.import_graph --xml area.osm --source-date YYYY-MM-DD
```
`.osm.pbf` files are not supported. Options: `--network-type walk|drive` (default `walk`), `--output PATH`.

- **Format:** GraphML written by OSMnx (directed multigraph; node `x`/`y` in degrees, edge `length` in metres), plus `<name>.meta.json` recording source, area, source date, import time and counts. For `--bbox` the source date is the download date.
- **Storage:** `backend/data/graph/roads.graphml` (ignored by git), or `RESQ_GRAPH_PATH`.
- **Loading:** once, on first use. Restart the server after replacing the file. `GET /api/v1/routes/status` reports whether it loads.
- **Filtering:** private or no-access roads, construction, proposed and mapped fords are removed; walk graphs omit motorways; drive graphs omit paths, steps and tracks. Only the largest mutually connected part is kept.
- **Attribution:** road data © OpenStreetMap contributors, ODbL (https://www.openstreetmap.org/copyright).

### Algorithm
Cost is edge length times the hazard factor. A route to one shelter uses A* with a great-circle heuristic, which never overestimates because edges are at least as long as the straight line and factors are at least 1. Nearest-shelter search runs one Dijkstra from the origin and compares every eligible shelter. Distance is the sum of edge lengths without penalties.

Origin and shelter snap to the nearest graph node, at most `RESQ_MAX_SNAP_METRES` (300) away. The gap is reported and not drawn.

### Shelter eligibility
Open, at least `headcount` (default 1) available beds reported, within snap range and reachable. Unreported beds count as ineligible. A request for a specific shelter without `headcount` is routed even with no beds reported, and the summary says so.

### Hazard provider
`app/routing/hazards.py` defines `HazardProvider.snapshot()`. Pass a provider to `create_app(settings, hazard_provider=...)`. Normal operation uses `EmptyHazardProvider` (`hazard_data: "not_connected"`). Test providers exist only in `tests/routing_fixtures.py`.

| Hazard | Effect |
|---|---|
| Confirmed blocked or high | segment never used |
| Confirmed moderate / low | cost x `RESQ_HAZARD_FACTOR_MODERATE` (3.0) / `_LOW` (1.5); largest wins |
| Unverified, expired or inactive | none |

If a connected provider raises, no route is returned (503). Segment ids are `<node>-<node>:<way id>` and apply to both directions. Part 6 should store each report's coordinates and map them with `RoadGraph.segments_near(lat, lon, radius_m)` against the currently loaded graph, because ids can change when the extract is re-imported. Ids that match nothing are logged.

### Route endpoints (public, prefix `/api/v1`)
| Endpoint | Body |
|---|---|
| `GET /routes/status` | |
| `POST /routes/nearest-shelter` | `latitude`, `longitude`, optional `headcount` (1 to 1000) |
| `POST /routes/to-shelter/{shelter_id}` | same |

Geometry is a GeoJSON LineString, `[longitude, latitude]`. Errors are `{"detail", "code"}`: 404 `SHELTER_NOT_FOUND`, `NO_OPEN_SHELTERS`, `NO_AVAILABLE_BEDS`, `NO_REACHABLE_SHELTER`; 409 `SHELTER_CLOSED`, `INSUFFICIENT_BEDS`; 422 `ORIGIN_OUTSIDE_COVERAGE`, `DESTINATION_OUTSIDE_COVERAGE`, `NO_ROUTE` or invalid input; 503 `GRAPH_UNAVAILABLE`, `HAZARD_DATA_UNAVAILABLE`. Bodies over 1024 bytes get 413.

### Limitations
- Coverage is only the imported area. Routes cannot leave it, so roads near its edge may be missing.
- ETA is given only for walk graphs: 1.2 m/s on dry roads, ignoring water, slope, crowds and mobility. Drive graphs return no ETA.
- No elevation, flood-depth or live road data. OSM may be incomplete or out of date.

## Security
Passwords are hashed with Argon2id (argon2-cffi defaults). Tokens are HS256 JWTs carrying `sub`, `type`, `iat`, `exp`; role and active state are read from the database on each request. Registration always creates a CITIZEN. **Logout does not revoke the token**: the client deletes it and it stays valid until expiry. There is no login rate limiting.

## Admin, demo data and managers
Run from `backend/`. The password is prompted for (or read from `RESQ_ADMIN_PASSWORD`).
```
python -m app.manage create-admin --email admin@example.com
python -m app.manage seed-demo          # needs RESQ_DEBUG=true
python -m app.manage assign-manager --email manager@example.com --shelter-id demo-shelter-1
```
Register the manager account first. Rerunning `create-admin` with the same email resets its password. `seed-demo` is safe to rerun; its shelters are marked `[DEMO]`, sit at coordinates 0,0 and are not real facilities.

## Connecting an Android phone over the local network
1. Connect laptop and phone to the same Wi-Fi or phone hotspot. Some public or guest networks block device-to-device traffic.
2. Bind to all interfaces. Bash: `RESQ_HOST=0.0.0.0 python -m app`. PowerShell: `$env:RESQ_HOST="0.0.0.0"; python -m app`.
3. Find the laptop's LAN IP: `ipconfig` (Windows), `ipconfig getifaddr en0` (macOS Wi-Fi), `hostname -I` (Linux).
4. On the phone open `http://<LAPTOP_LAN_IP>:8000/api/v1/health`.
5. If it fails, allow TCP port 8000 through the firewall. Windows, as administrator:
   `New-NetFirewallRule -DisplayName "ResQ dev" -Direction Inbound -Protocol TCP -LocalPort 8000 -Action Allow -Profile Private`

`localhost` / `127.0.0.1` on the phone means the phone itself. This needs no internet, but it does need a working local network; it does not provide communication between devices on different or no networks.

The Android debug build allows plain HTTP; release builds need HTTPS.

## Limitations
No migrations, rate limiting, HTTPS, token revocation, password reset or user-management API. Not production-ready.
