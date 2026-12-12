import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from tests.routing_fixtures import NODES, save_test_graph


@pytest.fixture
def graph_client(settings, tmp_path):
    path = tmp_path / "graph" / "test.graphml"
    save_test_graph(path)
    configured = settings.model_copy(update={"graph_path": path, "max_snap_metres": 50})
    with TestClient(create_app(configured), raise_server_exceptions=False) as client:
        yield client


def test_safe_zones_crud_permissions_and_bbox(client, make_user, admin):
    _, citizen_headers = make_user("z_citizen@example.com")

    # Citizen cannot create a safe zone
    denied = client.post(
        "/api/v1/safe-zones",
        json={"name": "Hilltop Stadium", "latitude": 15.39, "longitude": 75.11},
        headers=citizen_headers,
    )
    assert denied.status_code == 403

    created = client.post(
        "/api/v1/safe-zones",
        json={
            "name": "University High Ground",
            "description": "Elevated open plaza above flood level",
            "latitude": 15.395,
            "longitude": 75.120,
            "radius_m": 220,
            "accessibility": "Wheelchair accessible",
        },
        headers=admin,
    )
    assert created.status_code == 201
    zone = created.json()
    assert zone["is_verified"] is True and zone["radius_m"] == 220

    listed = client.get(
        "/api/v1/safe-zones?min_lat=15.0&max_lat=16.0&min_lon=75.0&max_lon=76.0",
        headers=citizen_headers,
    ).json()
    assert listed["total"] == 1 and listed["items"][0]["id"] == zone["id"]

    # Out-of-bounds bbox excludes it
    outside = client.get(
        "/api/v1/safe-zones?min_lat=10.0&max_lat=11.0&min_lon=75.0&max_lon=76.0",
        headers=citizen_headers,
    ).json()
    assert outside["total"] == 0

    # Deactivating hides from public list
    deleted = client.delete(f"/api/v1/safe-zones/{zone['id']}", headers=admin)
    assert deleted.status_code == 200 and deleted.json()["is_active"] is False
    assert client.get("/api/v1/safe-zones", headers=citizen_headers).json()["total"] == 0


def test_blocked_roads_only_include_verified_segment_matches(settings, tmp_path):
    path = tmp_path / "graph" / "test.graphml"
    save_test_graph(path)
    configured = settings.model_copy(update={"graph_path": path, "max_snap_metres": 50})
    with TestClient(create_app(configured), raise_server_exceptions=False) as gc:
        from app.models import Role, User

        # Register citizen + admin directly inside gc
        for email, role in (("rc@example.com", Role.CITIZEN), ("ra@example.com", Role.ADMIN)):
            reg = gc.post("/api/v1/auth/register", json={"full_name": "U", "email": email, "password": "Str0ng-pass-123"}).json()
            with gc.app.state.session_factory() as db:
                db.get(User, reg["id"]).role = role
                db.commit()
        h_c = {"Authorization": f"Bearer {gc.post('/api/v1/auth/login', json={'email': 'rc@example.com', 'password': 'Str0ng-pass-123'}).json()['access_token']}"}
        h_a = {"Authorization": f"Bearer {gc.post('/api/v1/auth/login', json={'email': 'ra@example.com', 'password': 'Str0ng-pass-123'}).json()['access_token']}"}

        # Midpoint of road edge 1->2
        lon1, lat1 = NODES[1]
        lon2, lat2 = NODES[2]
        mid_lat = (lat1 + lat2) / 2
        mid_lon = (lon1 + lon2) / 2

        # Submit unverified hazard with new category (ELECTRICAL_HAZARD / CRITICAL)
        pending = gc.post(
            "/api/v1/hazards",
            json={
                "category": "ELECTRICAL_HAZARD",
                "severity": "CRITICAL",
                "description": "Downed high-voltage pole across road",
                "latitude": mid_lat,
                "longitude": mid_lon,
            },
            headers={**h_c, "Idempotency-Key": "hz-block-0001"},
        )
        assert pending.status_code == 201
        hz_id = pending.json()["id"]

        # Unverified hazard must NOT appear in blocked roads
        before = gc.get("/api/v1/roads/blocked", headers=h_c).json()
        assert before["graph_available"] is True and before["total"] == 0

        # Verify hazard -> now matched OSM road polyline appears cleanly as blocked!
        assert gc.post(f"/api/v1/hazards/{hz_id}/verify", json={}, headers=h_a).status_code == 200
        after = gc.get("/api/v1/roads/blocked", headers=h_c).json()
        assert after["total"] >= 1
        seg = after["items"][0]
        assert seg["hazard_id"] == hz_id
        assert seg["is_blocked"] is True
        assert seg["verification_status"] == "VERIFIED"
        assert len(seg["coordinates"]) >= 2

