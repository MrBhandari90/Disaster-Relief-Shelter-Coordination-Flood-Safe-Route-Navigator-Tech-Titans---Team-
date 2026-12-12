import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.models import HazardReport
from tests.routing_fixtures import NODES, save_test_graph

H = "/api/v1/hazards"
VIEW = {"min_lat": -1, "max_lat": 1, "min_lon": -1, "max_lon": 1}
# On road 1-2, 55 m from any other road. Node 2 itself is a junction of three roads.
ON_ROAD_12 = {"latitude": 0.0, "longitude": 0.0005}
ON_ROAD_23 = {"latitude": 0.0, "longitude": 0.0015}
JUNCTION = {"latitude": 0.0, "longitude": 0.001}


def body(**extra):
    return {"category": "FLOOD", "severity": "HIGH", "description": "Water over the road",
            **ON_ROAD_12, **extra}


@pytest.fixture
def client(settings, tmp_path):
    path = tmp_path / "graph" / "test.graphml"
    save_test_graph(path)
    configured = settings.model_copy(update={
        "graph_path": path, "max_snap_metres": 50, "hazard_rate_limit_count": 3})
    with TestClient(create_app(configured), raise_server_exceptions=False) as c:
        yield c


@pytest.fixture
def users(make_user):
    return {"a": make_user("a@example.com"), "b": make_user("b@example.com")}


def submit(client, headers, **extra):
    r = client.post(H, json=body(**extra), headers=headers)
    assert r.status_code == 201, r.text
    return r.json()


def verify(client, admin, report_id, **json):
    return client.post(f"{H}/{report_id}/verify", json=json or None, headers=admin)


# ---- submission and validation -------------------------------------------------------

def test_submit_is_pending_and_belongs_to_caller(client, users):
    uid, headers = users["a"]
    report = submit(client, headers)
    assert report["status"] == "PENDING"
    assert report["reviewed_at"] is None and report["review_reason"] is None
    with client.app.state.session_factory() as db:
        assert db.get(HazardReport, report["id"]).reporter_id == uid


def test_submit_requires_login(client):
    assert client.post(H, json=body()).status_code == 401


@pytest.mark.parametrize("extra", [
    {"category": "METEOR"}, {"severity": "EXTREME"}, {"description": ""},
    {"description": "  "}, {"description": "x" * 1001}, {"latitude": 91}, {"longitude": -181},
    {"latitude": "abc"},
    # client-controlled identity / verification metadata is refused outright
    {"status": "VERIFIED"}, {"reporter_id": "someone"}, {"reviewed_by": "x"},
    {"expires_at": "2099-01-01T00:00:00Z"},
])
def test_invalid_input_rejected(client, users, extra):
    r = client.post(H, json=body(**extra), headers=users["a"][1])
    assert r.status_code == 422


def test_all_categories_and_severities_accepted(client, make_user):
    # a fresh user per call keeps the rate limit out of the way
    for i, (c, s) in enumerate([("FLOOD", "LOW"), ("ROAD_BLOCKAGE", "MODERATE"),
                                ("BRIDGE_DAMAGE", "HIGH"), ("DEBRIS", "CRITICAL"),
                                ("LANDSLIDE", "LOW"), ("OTHER", "LOW")]):
        h = make_user(f"u{i}@example.com")[1]
        assert client.post(H, json=body(category=c, severity=s), headers=h).status_code == 201


def test_rate_limit(client, users):
    h = users["a"][1]
    for _ in range(3):
        submit(client, h)
    r = client.post(H, json=body(), headers=h)
    assert r.status_code == 429 and "Retry-After" in r.headers
    assert client.post(H, json=body(), headers=users["b"][1]).status_code == 201


def test_oversized_body_rejected(client, users):
    r = client.post(H, json=body(description="x" * 20000), headers=users["a"][1])
    assert r.status_code == 413


# ---- listing, history, privacy -------------------------------------------------------

def test_viewport_filter_and_visibility(client, users, admin):
    a = users["a"][1]
    pending = submit(client, a)
    far = submit(client, a, latitude=10.0, longitude=10.0)
    verified = submit(client, a, description="Bridge cracked")
    assert verify(client, admin, verified["id"]).status_code == 200

    anon = client.get(H, params=VIEW).json()
    assert [i["id"] for i in anon["items"]] == [verified["id"]]  # anonymous: verified only
    signed = client.get(H, params=VIEW, headers=users["b"][1]).json()
    assert {i["id"] for i in signed["items"]} == {pending["id"], verified["id"]}
    assert far["id"] not in {i["id"] for i in signed["items"]}
    assert client.get(H, params=VIEW, headers=users["b"][1]).json()["revision"] == anon["revision"]
    # only administrators can list rejected / expired
    assert client.get(H, params={**VIEW, "status": "REJECTED"}, headers=users["b"][1]).status_code == 403
    assert client.get(H, params={**VIEW, "status": "PENDING"}).status_code == 403
    assert client.get(H, params={**VIEW, "status": "REJECTED"}, headers=admin).status_code == 200
    assert client.get(H, params={"min_lat": 5, "max_lat": 1, "min_lon": 0, "max_lon": 1}).status_code == 422
    assert client.get(H, params={"min_lat": 0}).status_code == 422


def test_reporter_identity_is_hidden(client, users, admin):
    uid, headers = users["a"]
    report = submit(client, headers)
    verify(client, admin, report["id"])
    public = client.get(f"{H}/{report['id']}")
    assert public.status_code == 200
    assert uid not in public.text and "reporter" not in public.text
    assert uid not in client.get(H, params=VIEW, headers=users["b"][1]).text
    assert "a@example.com" not in client.get(H, params=VIEW).text
    assert uid in client.get(f"{H}/{report['id']}", headers=admin).text  # admin sees opaque id only


def test_non_public_reports_are_hidden(client, users, admin):
    r = submit(client, users["a"][1])
    assert client.post(f"{H}/{r['id']}/reject", json={"reason": "duplicate"}, headers=admin).status_code == 200
    assert client.get(f"{H}/{r['id']}").status_code == 404
    assert client.get(f"{H}/{r['id']}", headers=users["b"][1]).status_code == 404
    own = client.get(f"{H}/{r['id']}", headers=users["a"][1]).json()
    assert own["status"] == "REJECTED" and own["review_reason"] == "duplicate"


def test_my_reports(client, users):
    submit(client, users["a"][1])
    submit(client, users["a"][1], description="second one")
    mine = client.get(f"{H}/mine", headers=users["a"][1]).json()
    assert mine["total"] == 2 and mine["items"][0]["description"] == "second one"
    assert client.get(f"{H}/mine", headers=users["b"][1]).json()["total"] == 0
    assert client.get(f"{H}/mine").status_code == 401


# ---- verification, authorization, transitions ----------------------------------------

def test_only_admin_may_review(client, users, make_user):
    r = submit(client, users["a"][1])
    manager = make_user("m@example.com", "SHELTER_MANAGER")[1]
    for who in (users["b"][1], users["a"][1], manager):
        assert client.post(f"{H}/{r['id']}/verify", headers=who).status_code == 403
        assert client.post(f"{H}/{r['id']}/reject", json={"reason": "no way"}, headers=who).status_code == 403
        assert client.post(f"{H}/{r['id']}/expire", headers=who).status_code == 403
    assert client.post(f"{H}/{r['id']}/verify").status_code == 401
    assert client.get(f"{H}/{r['id']}/history", headers=users["a"][1]).status_code == 403


def test_admin_cannot_review_own_report(client, admin):
    r = submit(client, admin)
    assert verify(client, admin, r["id"]).status_code == 403
    assert client.post(f"{H}/{r['id']}/reject", json={"reason": "my own"}, headers=admin).status_code == 403
    assert client.get(f"{H}/mine", headers=admin).json()["items"][0]["status"] == "PENDING"


def test_verify_sets_server_metadata_and_history(client, users, admin):
    r = submit(client, users["a"][1])
    v = verify(client, admin, r["id"], valid_for_hours=2, note="Seen on camera")
    assert v.status_code == 200
    out = v.json()
    assert out["status"] == "VERIFIED" and out["reviewed_by"] and out["reviewed_at"]
    assert out["expires_at"] and out["review_reason"] == "Seen on camera"
    events = client.get(f"{H}/{r['id']}/history", headers=admin).json()
    assert [(e["from_status"], e["to_status"]) for e in events] == [
        (None, "PENDING"), ("PENDING", "VERIFIED")]
    assert events[1]["actor_id"] == out["reviewed_by"]


def test_rejection_needs_reason(client, users, admin):
    r = submit(client, users["a"][1])
    for bad in ({}, {"reason": ""}, {"reason": "  "}, {"reason": "x" * 501}):
        assert client.post(f"{H}/{r['id']}/reject", json=bad, headers=admin).status_code == 422
    assert client.post(f"{H}/{r['id']}/reject", headers=admin).status_code == 422
    ok = client.post(f"{H}/{r['id']}/reject", json={"reason": "Not a hazard"}, headers=admin)
    assert ok.status_code == 200 and ok.json()["status"] == "REJECTED"


def test_invalid_transitions(client, users, admin):
    a = users["a"][1]
    rejected = submit(client, a)
    client.post(f"{H}/{rejected['id']}/reject", json={"reason": "wrong place"}, headers=admin)
    assert verify(client, admin, rejected["id"]).status_code == 409  # REJECTED is final
    assert client.post(f"{H}/{rejected['id']}/expire", headers=admin).status_code == 409

    ok = submit(client, a)
    verify(client, admin, ok["id"])
    assert verify(client, admin, ok["id"]).status_code == 409  # double verify
    assert client.post(f"{H}/{ok['id']}/reject", json={"reason": "changed mind"}, headers=admin).status_code == 409
    assert client.post(f"{H}/{ok['id']}/expire", headers=admin).status_code == 200
    assert verify(client, admin, ok["id"]).status_code == 409  # EXPIRED is final
    assert client.post(f"{H}/missing/verify", headers=admin).status_code == 404


def test_verified_report_expires_automatically(client, users, admin):
    r = submit(client, users["a"][1])
    verify(client, admin, r["id"])
    with client.app.state.session_factory() as db:
        from datetime import datetime, timedelta, timezone
        db.get(HazardReport, r["id"]).expires_at = (
            datetime.now(timezone.utc) - timedelta(minutes=1)).replace(tzinfo=None)
        db.commit()
    assert client.get(H, params=VIEW).json()["items"] == []
    own = client.get(f"{H}/mine", headers=users["a"][1]).json()["items"][0]
    assert own["status"] == "EXPIRED"
    events = client.get(f"{H}/{r['id']}/history", headers=admin).json()
    assert events[-1]["to_status"] == "EXPIRED" and events[-1]["actor_id"] is None


# ---- routing integration -------------------------------------------------------------

@pytest.fixture
def shelter(client, admin, make_shelter):
    def make(node, beds=10):
        lon, lat = NODES[node]
        s = make_shelter("Shelter", latitude=lat, longitude=lon)
        url = f"/api/v1/shelters/{s['id']}"
        client.patch(f"{url}/resources", json={"expected_version": 0,
                     "beds": {"available": beds, "total": 100}}, headers=admin)
        client.patch(f"{url}/status", json={"is_open": True}, headers=admin)
        return s["id"]
    return make


def route(client, shelter_id):
    return client.post(f"/api/v1/routes/to-shelter/{shelter_id}",
                       json={"latitude": 0.0, "longitude": 0.0})


def coords(response):
    return [tuple(c) for c in response.json()["geometry"]["coordinates"]]


DIRECT = [(0.0, 0.0), (0.001, 0.0), (0.002, 0.0)]
DETOUR = [(0.0, 0.0), (0.0, 0.001), (0.001, 0.001), (0.001, 0.0), (0.002, 0.0)]


@pytest.mark.parametrize("state", ["pending", "rejected", "expired"])
def test_non_verified_reports_do_not_affect_routing(client, users, admin, shelter, state):
    target = shelter(3)
    r = submit(client, users["a"][1], severity="CRITICAL")
    if state == "rejected":
        client.post(f"{H}/{r['id']}/reject", json={"reason": "bogus"}, headers=admin)
    if state == "expired":
        verify(client, admin, r["id"])
        client.post(f"{H}/{r['id']}/expire", headers=admin)
    resp = route(client, target)
    assert resp.status_code == 200 and coords(resp) == DIRECT
    assert resp.json()["safety"]["hazard_penalties_applied"] is False


@pytest.mark.parametrize("severity", ["HIGH", "CRITICAL"])
def test_verified_high_or_critical_blocks_road(client, users, admin, shelter, severity):
    target = shelter(3)
    before = route(client, target).json()["safety"]["hazard_revision"]
    r = submit(client, users["a"][1], severity=severity)
    verify(client, admin, r["id"])
    resp = route(client, target)
    assert resp.status_code == 200 and coords(resp) == DETOUR
    safety = resp.json()["safety"]
    assert safety["hazard_penalties_applied"] is True
    assert safety["hazard_revision"] != before
    assert "guaranteed" not in safety["summary"].lower()
    assert client.get(f"{H}/revision").json()["revision"] == safety["hazard_revision"]
    # expiry restores the direct road and changes the revision again
    client.post(f"{H}/{r['id']}/expire", headers=admin)
    again = route(client, target)
    assert coords(again) == DIRECT
    assert again.json()["safety"]["hazard_revision"] == before


def test_low_hazard_is_penalised_not_blocked(client, users, admin, shelter):
    target = shelter(3)
    r = submit(client, users["a"][1], severity="LOW")
    verify(client, admin, r["id"])
    resp = route(client, target)
    # direct costs 1.5 + 1 edge-lengths, the detour 4: the penalised road is still cheaper
    assert coords(resp) == DIRECT
    assert resp.json()["safety"]["penalised_segments_on_route"] == 1


def test_duplicate_reports_on_same_road_do_not_stack(client, users, admin, shelter, make_user):
    target = shelter(3)
    for i in range(2):
        r = submit(client, make_user(f"d{i}@example.com")[1], severity="LOW")
        verify(client, admin, r["id"])
    safety = route(client, target).json()["safety"]
    assert safety["penalised_segments_on_route"] == 1
    assert "2 confirmed" in safety["summary"]


def test_no_route_when_every_road_is_blocked(client, users, admin, shelter):
    target = shelter(3)
    r = submit(client, users["a"][1], severity="CRITICAL", **ON_ROAD_23)  # only way to node 3
    verify(client, admin, r["id"])
    resp = route(client, target)
    assert resp.status_code in (404, 409, 422)
    assert resp.json()["code"] == "NO_ROUTE"
    nearest = client.post("/api/v1/routes/nearest-shelter", json={"latitude": 0.0, "longitude": 0.0})
    assert nearest.status_code == 404 and nearest.json()["code"] == "NO_REACHABLE_SHELTER"


def test_ambiguous_junction_report_is_not_guessed(client, users, admin, shelter):
    target = shelter(3)
    r = submit(client, users["a"][1], severity="CRITICAL", **JUNCTION)
    verify(client, admin, r["id"])
    resp = route(client, target)
    assert coords(resp) == DIRECT  # nothing was guessed
    safety = resp.json()["safety"]
    assert safety["unmatched_hazards"] == 1 and "NOT applied" in safety["summary"]
    assert safety["hazard_penalties_applied"] is False


def test_report_far_from_any_road_is_unmatched(client, users, admin, shelter):
    target = shelter(3)
    r = submit(client, users["a"][1], severity="CRITICAL", latitude=0.0005, longitude=0.0005)
    verify(client, admin, r["id"])  # 55 m from the nearest road, beyond the 30 m threshold
    safety = route(client, target).json()["safety"]
    assert safety["unmatched_hazards"] == 1 and safety["hazard_penalties_applied"] is False


def test_init_db_adds_hazard_tables_and_keeps_existing_rows(tmp_path):
    """Migration strategy: init_db uses create_all, which only adds missing tables."""
    from sqlalchemy import inspect, select
    from app.db.base import Base
    from app.db.init_db import init_db
    from app.db.session import build_engine
    from app.models import User

    engine = build_engine(f"sqlite:///{(tmp_path / 'old.db').as_posix()}")
    old = [t for n, t in Base.metadata.tables.items() if not n.startswith("hazard_")]
    Base.metadata.create_all(engine, tables=old)  # the Part 5 schema
    with engine.begin() as c:
        c.execute(User.__table__.insert().values(
            id="u1", full_name="Old", email="old@example.com", password_hash="x", role="CITIZEN",
            is_active=True, created_at=__import__("datetime").datetime(2026, 1, 1),
            updated_at=__import__("datetime").datetime(2026, 1, 1)))
    assert "hazard_reports" not in inspect(engine).get_table_names()
    init_db(engine)
    assert {"hazard_reports", "hazard_events"} <= set(inspect(engine).get_table_names())
    with engine.connect() as c:
        assert c.execute(select(User.__table__.c.email)).scalar() == "old@example.com"
