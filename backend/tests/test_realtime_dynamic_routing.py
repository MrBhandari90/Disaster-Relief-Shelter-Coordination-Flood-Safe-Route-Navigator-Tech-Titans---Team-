"""End-to-end tests for real-time WebSocket hazard events, STRtree indexing, and same-shelter rerouting."""
import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.routing.db_hazards import DatabaseHazardProvider
from tests.routing_fixtures import NODES, save_test_graph
from tests.test_hazards import DIRECT, DETOUR, ON_ROAD_23, coords, route, submit, verify

H = "/api/v1/hazards"


@pytest.fixture
def env(settings, tmp_path):
    path = tmp_path / "graph" / "test.graphml"
    save_test_graph(path)
    configured = settings.model_copy(update={"graph_path": path, "max_snap_metres": 50})
    app = create_app(configured)
    provider = DatabaseHazardProvider(app.state.session_factory, app.state.route_service.graphs, configured)
    app.state.route_service.hazards = provider
    with TestClient(app, raise_server_exceptions=False) as client:
        yield client


def _make_shelter(client, make_shelter, admin, node, name, beds=10):
    lon, lat = NODES[node]
    s = make_shelter(name, latitude=lat, longitude=lon)
    assert client.patch(
        f"/api/v1/shelters/{s['id']}/resources",
        json={"expected_version": 0, "beds": {"available": beds, "total": 50}},
        headers=admin,
    ).status_code == 200
    assert client.patch(f"/api/v1/shelters/{s['id']}/status", json={"is_open": True}, headers=admin).status_code == 200
    return s["id"]


def test_websocket_requires_valid_token(env):
    with pytest.raises(Exception):
        with env.websocket_connect("/api/v1/hazards/ws"):
            pass
    with pytest.raises(Exception):
        with env.websocket_connect("/api/v1/hazards/ws?token=invalid"):
            pass


def test_realtime_websocket_publishes_confirm_and_resolve_with_segment_ids(env, make_user, admin, make_shelter):
    target = _make_shelter(env, make_shelter, admin, 3, "North Shelter")
    _, citizen_hdr = make_user("cit_ws@example.com")
    token = citizen_hdr["Authorization"].removeprefix("Bearer ")

    # Initial shortest route contains exact OSM segment_ids and direct geometry
    initial = route(env, target).json()
    assert [tuple(p) for p in initial["geometry"]["coordinates"]] == DIRECT
    assert len(initial["segment_ids"]) == 2
    blocked_seg = initial["segment_ids"][0]

    with env.websocket_connect(f"/api/v1/hazards/ws?token={token}") as ws:
        hello = ws.receive_json()
        assert hello["event_type"] == "CONNECTED"
        assert hello["revision"] == initial["safety"]["hazard_revision"]

        # Submit pending hazard on first road segment -> warning event emitted, route NOT blocked yet
        pending = submit(env, citizen_hdr, category="FLOOD", severity="CRITICAL")
        ws_pending = ws.receive_json()
        assert ws_pending["event_type"] == "HAZARD_PENDING"
        assert ws_pending["hazard_id"] == pending["id"]
        assert blocked_seg in ws_pending["segment_ids"]
        assert [tuple(p) for p in route(env, target).json()["geometry"]["coordinates"]] == DIRECT

        # Admin confirms hazard -> HAZARD_CONFIRMED published immediately & route reroutes to SAME shelter
        verify(env, admin, pending["id"])
        ws_confirm = ws.receive_json()
        assert ws_confirm["event_type"] == "HAZARD_CONFIRMED"
        assert ws_confirm["hazard_status"] == "VERIFIED"
        assert blocked_seg in ws_confirm["segment_ids"]

        rerouted = route(env, target).json()
        assert rerouted["shelter_id"] == target
        assert [tuple(p) for p in rerouted["geometry"]["coordinates"]] == DETOUR
        assert blocked_seg not in rerouted["segment_ids"]

        # Unrelated hazard elsewhere on map (edge 6-7) does not affect active route
        unrelated = submit(env, citizen_hdr, category="DEBRIS", severity="HIGH", latitude=0.0, longitude=0.0205)
        ws.receive_json()  # HAZARD_PENDING
        verify(env, admin, unrelated["id"])
        ws_unrel = ws.receive_json()
        assert ws_unrel["event_type"] == "HAZARD_CONFIRMED"
        assert not set(ws_unrel["segment_ids"]).intersection(rerouted["segment_ids"])
        still_detour = route(env, target).json()
        assert [tuple(p) for p in still_detour["geometry"]["coordinates"]] == DETOUR

        # Resolve confirmed hazard on (1,2) -> HAZARD_RESOLVED published & original shortest path returns
        res = env.post(f"{H}/{pending['id']}/resolve", headers=admin)
        assert res.status_code == 200
        ws_resolved = ws.receive_json()
        assert ws_resolved["event_type"] == "HAZARD_RESOLVED"
        assert blocked_seg in ws_resolved["segment_ids"]

        restored = route(env, target).json()
        assert [tuple(p) for p in restored["geometry"]["coordinates"]] == DIRECT


def test_all_routes_blocked_returns_422_no_route_while_alternative_shelter_is_reachable(env, make_user, admin, make_shelter):
    primary = _make_shelter(env, make_shelter, admin, 3, "Primary Hall")
    backup = _make_shelter(env, make_shelter, admin, 5, "Backup School")
    _, citizen_hdr = make_user("cit_blk@example.com")

    h = submit(env, citizen_hdr, category="ROAD_BLOCKAGE", severity="CRITICAL", **ON_ROAD_23)
    verify(env, admin, h["id"])

    # Same-shelter request fails cleanly when all paths to primary are blocked
    resp = route(env, primary)
    assert resp.status_code == 422
    assert resp.json()["code"] == "NO_ROUTE"

    # Alternative shelter search succeeds
    alt = env.post("/api/v1/routes/nearest-shelter", json={"latitude": 0.0, "longitude": 0.0})
    assert alt.status_code == 200
    assert alt.json()["shelter_id"] == backup

