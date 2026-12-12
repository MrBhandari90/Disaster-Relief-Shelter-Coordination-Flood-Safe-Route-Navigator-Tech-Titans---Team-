from datetime import datetime, timedelta, timezone

import pytest

S = "/api/v1/sos"


def iso(delta_s=0):
    return (datetime.now(timezone.utc) + timedelta(seconds=delta_s)).isoformat()


def body(**extra):
    return {"category": "TRAPPED", "headcount": 3, "notes": "Second floor, water rising",
            "latitude": 12.97, "longitude": 77.59, "accuracy_m": 12.5,
            "location_captured_at": iso(-5), **extra}


def key(n="key-00000001"):
    return {"Idempotency-Key": n}


@pytest.fixture
def users(make_user):
    return {"a": make_user("a@example.com"), "b": make_user("b@example.com")}


def send(client, headers, payload=None, k="key-00000001"):
    return client.post(S, json=payload or body(), headers={**headers, **key(k)})


def test_create_requires_login_and_key(client, users):
    assert client.post(S, json=body(), headers=key()).status_code == 401
    assert client.post(S, json=body(), headers=users["a"][1]).status_code == 422
    for bad in ("short", "has space 12345", "x" * 65):
        assert client.post(S, json=body(), headers={**users["a"][1], **key(bad)}).status_code == 422


def test_create_stores_authenticated_sender(client, users, admin):
    uid, h = users["a"]
    r = send(client, h)
    assert r.status_code == 201
    out = r.json()
    assert out["status"] == "UNACKNOWLEDGED" and out["headcount"] == 3
    assert "sender_id" not in out and "idempotency_key" not in out
    alerts = client.get(S, headers=admin).json()["items"]
    assert alerts[0]["sender_id"] == uid


def test_send_without_location(client, users):
    r = send(client, users["a"][1], {"headcount": 1, "category": "MEDICAL"})
    assert r.status_code == 201 and r.json()["latitude"] is None


@pytest.mark.parametrize("extra", [
    {"latitude": 91}, {"longitude": 181}, {"latitude": None},  # lat without lon
    {"headcount": 0}, {"headcount": 1001}, {"headcount": "3"}, {"headcount": 1.5},
    {"notes": "x" * 1001}, {"notes": "   "}, {"category": "ALIEN"},
    {"accuracy_m": -1}, {"location_captured_at": None},
    {"location_captured_at": "2026-01-01T10:00:00"},       # no time zone
    {"location_captured_at": iso(3600)},                   # future
    {"status": "ACKNOWLEDGED"}, {"sender_id": "x"},        # client-controlled fields
])
def test_validation(client, users, extra):
    assert send(client, users["a"][1], body(**extra)).status_code == 422


def test_accuracy_without_location_rejected(client, users):
    assert send(client, users["a"][1], {"headcount": 1, "accuracy_m": 5}).status_code == 422


def test_retry_is_idempotent(client, users, admin):
    h = users["a"][1]
    payload = body()
    first = send(client, h, payload)
    again = send(client, h, payload)
    assert first.status_code == 201 and again.status_code == 200
    assert first.json()["id"] == again.json()["id"]
    assert client.get(S, headers=admin).json()["total"] == 1
    # same key, different content: refused, original untouched
    assert send(client, h, body(headcount=9)).status_code == 409
    # another user may reuse the key
    assert send(client, users["b"][1], payload).status_code == 201
    assert client.get(S, headers=admin).json()["total"] == 2


def test_own_history_is_private(client, users):
    send(client, users["a"][1])
    send(client, users["a"][1], k="key-00000002")
    assert len(client.get(f"{S}/mine", headers=users["a"][1]).json()) == 2
    assert client.get(f"{S}/mine", headers=users["b"][1]).json() == []
    assert client.get(f"{S}/mine").status_code == 401


def test_precise_data_only_for_responders(client, users, make_user):
    send(client, users["a"][1])
    manager = make_user("m@example.com", "SHELTER_MANAGER")[1]
    for who in (users["b"][1], manager):
        assert client.get(S, headers=who).status_code == 403
    assert client.get(S).status_code == 401
    for path in ("hazards", "shelters"):  # nothing leaks through public map data
        assert "Second floor" not in client.get(f"/api/v1/{path}", params={
            "min_lat": -90, "max_lat": 90, "min_lon": -180, "max_lon": 180}).text


def test_acknowledge_resolve_flow_and_audit(client, users, admin):
    uid, h = users["a"]
    alert = send(client, h).json()
    ack = client.post(f"{S}/{alert['id']}/acknowledge", json={"note": "Team 4 en route"}, headers=admin)
    assert ack.status_code == 200 and ack.json()["status"] == "ACKNOWLEDGED"
    mine = client.get(f"{S}/mine", headers=h).json()[0]
    assert mine["status"] == "ACKNOWLEDGED" and "actor_id" not in mine
    assert client.post(f"{S}/{alert['id']}/acknowledge", headers=admin).status_code == 409
    assert client.post(f"{S}/{alert['id']}/resolve", headers=admin).json()["status"] == "RESOLVED"
    assert client.post(f"{S}/{alert['id']}/resolve", headers=admin).status_code == 409
    assert client.post(f"{S}/{alert['id']}/cancel", headers=h).status_code == 409
    events = client.get(f"{S}/{alert['id']}/history", headers=admin).json()
    assert [e["to_status"] for e in events] == ["UNACKNOWLEDGED", "ACKNOWLEDGED", "RESOLVED"]
    assert events[1]["note"] == "Team 4 en route"
    assert client.get(S, headers=admin).json()["total"] == 0  # resolved leaves the active list
    assert client.get(S, params={"status": "RESOLVED"}, headers=admin).json()["total"] == 1


def test_only_responders_can_acknowledge(client, users):
    alert = send(client, users["a"][1]).json()
    for who in (users["a"][1], users["b"][1]):
        for action in ("acknowledge", "resolve"):
            assert client.post(f"{S}/{alert['id']}/{action}", headers=who).status_code == 403
    assert client.get(f"{S}/{alert['id']}/history", headers=users["a"][1]).status_code == 403


def test_responder_cannot_ack_own_alert(client, admin):
    alert = send(client, admin).json()
    assert client.post(f"{S}/{alert['id']}/acknowledge", headers=admin).status_code == 403


def test_sender_can_cancel_only_own(client, users, admin):
    alert = send(client, users["a"][1]).json()
    assert client.post(f"{S}/{alert['id']}/cancel", headers=users["b"][1]).status_code == 404
    ok = client.post(f"{S}/{alert['id']}/cancel", json={"note": "false alarm"}, headers=users["a"][1])
    assert ok.json()["status"] == "CANCELLED"
    assert client.post(f"{S}/{alert['id']}/acknowledge", headers=admin).status_code == 409
    assert client.post(f"{S}/nope/acknowledge", headers=admin).status_code == 404


def test_stale_location_is_labelled(client, users, admin):
    send(client, users["a"][1], body(location_captured_at=iso(-3600)))
    item = client.get(S, headers=admin).json()["items"][0]
    assert item["location_stale"] is True and item["location_age_s"] >= 3500
    send(client, users["a"][1], body(location_captured_at=iso(-2)), k="key-00000002")
    fresh = client.get(S, headers=admin).json()["items"][0]
    assert fresh["location_stale"] is False


def test_oversized_body(client, users):
    assert send(client, users["a"][1], body(notes="x" * 20000)).status_code == 413


def test_sos_tables_added_without_touching_old_rows(tmp_path):
    from sqlalchemy import inspect
    from app.db.base import Base
    from app.db.init_db import init_db
    from app.db.session import build_engine
    engine = build_engine(f"sqlite:///{(tmp_path / 'o.db').as_posix()}")
    Base.metadata.create_all(engine, tables=[t for n, t in Base.metadata.tables.items()
                                             if not n.startswith("sos_")])
    init_db(engine)
    assert {"sos_alerts", "sos_events"} <= set(inspect(engine).get_table_names())


def test_hybrid_sos_fields_and_sender_name(client, users, admin):
    payload = body(location_is_last_known=True, client_created_at=iso(-10))
    r = send(client, users["a"][1], payload, k="hybrid-key-0001")
    assert r.status_code == 201
    out = r.json()
    assert out["location_is_last_known"] is True
    assert out["status"] == "UNACKNOWLEDGED"
    item = client.get(S, headers=admin).json()["items"][0]
    assert item["sender_name"] == "Test User"
    assert item["location_is_last_known"] is True
    # Retrying with same Idempotency-Key returns 200 and does not duplicate
    replay = send(client, users["a"][1], payload, k="hybrid-key-0001")
    assert replay.status_code == 200 and replay.json()["id"] == out["id"]
    assert client.get(S, headers=admin).json()["total"] == 1


def test_accuracy_or_last_known_without_location_rejected(client, users):
    assert send(client, users["a"][1], {"headcount": 1, "location_is_last_known": True}).status_code == 422


def test_existing_sos_table_migrates_new_columns_nondestructively(tmp_path):
    from sqlalchemy import inspect, text
    from app.db.init_db import init_db
    from app.db.session import build_engine

    engine = build_engine(f"sqlite:///{(tmp_path / 'legacy.db').as_posix()}")
    with engine.begin() as conn:
        conn.execute(text(
            "CREATE TABLE sos_alerts (id VARCHAR(36) PRIMARY KEY, sender_id VARCHAR(36), "
            "idempotency_key VARCHAR(64), category VARCHAR(20), headcount INTEGER, "
            "notes VARCHAR(1000), latitude FLOAT, longitude FLOAT, accuracy_m FLOAT, "
            "location_captured_at DATETIME, created_at DATETIME, status VARCHAR(20), updated_at DATETIME)"
        ))
        conn.execute(text(
            "INSERT INTO sos_alerts (id, sender_id, idempotency_key, category, headcount, status) "
            "VALUES ('old-1', 'u1', 'k1', 'OTHER', 1, 'UNACKNOWLEDGED')"
        ))
    init_db(engine)
    cols = {c["name"] for c in inspect(engine).get_columns("sos_alerts")}
    assert {"sender_name", "location_is_last_known", "client_created_at"} <= cols
    with engine.connect() as conn:
        row = conn.execute(text("SELECT id, location_is_last_known FROM sos_alerts WHERE id='old-1'")).one()
        assert row[0] == "old-1" and row[1] == 0
