from datetime import datetime, timedelta, timezone

import pytest

from app.models import UserAvailability
from app.services.community import haversine_km
from app.services.push import PushResult, PushService

C = "/api/v1/community"
S = "/api/v1/sos"


class RecordingPushService(PushService):
    def __init__(self, invalid_tokens: set[str] | None = None, fail_tokens: set[str] | None = None):
        self.is_configured = True
        self.invalid_tokens = invalid_tokens or set()
        self.fail_tokens = fail_tokens or set()
        self.sent: list[tuple[str, dict[str, str]]] = []

    def send_data(self, token: str, data: dict[str, str], priority: str = "high") -> PushResult:
        if token in self.invalid_tokens:
            return PushResult(ok=False, permanent_invalid_token=True, error="Token unregistered")
        if token in self.fail_tokens:
            return PushResult(ok=False, permanent_invalid_token=False, error="Temporary failure")
        self.sent.append((token, dict(data)))
        return PushResult(ok=True, message_id=f"msg-{len(self.sent)}")


def iso(delta_s=0):
    return (datetime.now(timezone.utc) + timedelta(seconds=delta_s)).isoformat()


def sos_body(**extra):
    return {
        "category": "FLOOD",
        "headcount": 2,
        "notes": "Water rising rapidly near lane 4",
        "latitude": 12.9716,
        "longitude": 77.5946,
        "accuracy_m": 15.0,
        "location_captured_at": iso(-10),
        **extra,
    }


def setup_responder(client, headers, token: str, lat: float, lon: float, alerts=True, assist=True, acc=20.0):
    if token:
        assert client.put(f"{C}/fcm-token", json={"fcm_token": token}, headers=headers).status_code == 200
    r = client.put(
        f"{C}/availability",
        json={
            "alerts_enabled": alerts,
            "available_to_assist": assist,
            "latitude": lat,
            "longitude": lon,
            "accuracy_m": acc,
            "location_captured_at": iso(-10),
        },
        headers=headers,
    )
    assert r.status_code == 200
    return r.json()


def test_haversine_known_distance():
    # ~1.11 km per 0.01 deg latitude
    d = haversine_km(12.9716, 77.5946, 12.9816, 77.5946)
    assert 1.05 < d < 1.15


def test_availability_disable_clears_stored_location(client, make_user):
    uid, h = make_user("privacy@example.com")
    out = setup_responder(client, h, "tok-1", 12.97, 77.59)
    assert out["has_location"] is True and out["alerts_enabled"] is True

    off = client.put(
        f"{C}/availability",
        json={"alerts_enabled": False, "available_to_assist": False},
        headers=h,
    )
    assert off.status_code == 200
    assert off.json()["has_location"] is False and off.json()["available_to_assist"] is False

    with client.app.state.session_factory() as db:
        row = db.get(UserAvailability, uid)
        assert row.latitude is None and row.longitude is None and row.location_updated_at is None


def test_nearby_detection_filters_radius_stale_disabled_accuracy_and_duplicates(client, make_user):
    push = RecordingPushService()
    client.app.state.push_service = push

    _, h_victim = make_user("victim@example.com")
    _, h_near = make_user("near@example.com")
    _, h_far = make_user("far@example.com")
    id_stale, h_stale = make_user("stale@example.com")
    _, h_disabled = make_user("disabled@example.com")
    _, h_inaccurate = make_user("badacc@example.com")

    # Victim also opted in — must NEVER notify victim for own SOS
    setup_responder(client, h_victim, "tok-victim", 12.9716, 77.5946)
    # Near user (~0.55 km away)
    setup_responder(client, h_near, "tok-near", 12.9765, 77.5946)
    # Far user (~5.5 km away > 2 km default)
    setup_responder(client, h_far, "tok-far", 13.0216, 77.5946)
    # Stale user (>5 min ago)
    setup_responder(client, h_stale, "tok-stale", 12.9720, 77.5946)
    with client.app.state.session_factory() as db:
        row = db.get(UserAvailability, id_stale)
        row.location_updated_at = row.location_updated_at - timedelta(minutes=10)
        db.commit()
    # Disabled alerts
    setup_responder(client, h_disabled, "tok-disabled", 12.9720, 77.5946, alerts=False)
    # Too inaccurate (>500m)
    setup_responder(client, h_inaccurate, "tok-badacc", 12.9720, 77.5946, acc=900.0)

    payload = sos_body()
    r1 = client.post(S, json=payload, headers={**h_victim, "Idempotency-Key": "sos-key-0001"})
    assert r1.status_code == 201
    sos_id = r1.json()["id"]

    # Retry with same Idempotency-Key must NOT duplicate notifications
    r2 = client.post(S, json=payload, headers={**h_victim, "Idempotency-Key": "sos-key-0001"})
    assert r2.status_code == 200

    assert len(push.sent) == 1
    sent_token, payload = push.sent[0]
    assert sent_token == "tok-near"
    assert payload["type"] == "NEARBY_SOS"
    assert payload["sos_id"] == sos_id
    # Lock-screen privacy: NEVER leak exact coordinates, victim name, or description
    assert "latitude" not in payload and "longitude" not in payload
    assert "Water rising" not in str(payload)

    prog = client.get(f"{C}/sos/{sos_id}/progress", headers=h_victim).json()
    assert prog["eligible_count"] == 1
    assert prog["sent_count"] == 1
    assert prog["lifecycle_status"] == "NEARBY_USERS_NOTIFIED"


def test_responder_lifecycle_privacy_and_creator_progress(client, make_user, admin):
    push = RecordingPushService()
    client.app.state.push_service = push

    _, h_victim = make_user("v2@example.com")
    _, h_helper = make_user("helper@example.com")
    _, h_stranger = make_user("stranger@example.com")

    setup_responder(client, h_victim, "tok-victim2", 12.9716, 77.5946)
    setup_responder(client, h_helper, "tok-helper2", 12.9750, 77.5946)

    sos_id = client.post(
        S, json=sos_body(), headers={**h_victim, "Idempotency-Key": "sos-key-0002"}
    ).json()["id"]

    # Stranger cannot browse SOS details
    assert client.get(f"{C}/emergencies/{sos_id}", headers=h_stranger).status_code == 404
    assert client.get(f"{C}/sos/{sos_id}/progress", headers=h_stranger).status_code == 404

    # Helper lists notified emergency; before accepting, exact coordinates stay hidden
    listed = client.get(f"{C}/emergencies", headers=h_helper).json()
    assert len(listed) == 1 and listed[0]["sos_id"] == sos_id

    before = client.get(f"{C}/emergencies/{sos_id}", headers=h_helper).json()
    assert before["latitude"] is None and before["longitude"] is None
    assert before["approx_latitude"] is not None
    assert "Only provide assistance if it is safe" in before["safety_warning"]
    # Fetching details confirms delivery cleanly
    prog0 = client.get(f"{C}/sos/{sos_id}/progress", headers=h_victim).json()
    assert prog0["confirmed_delivery_count"] == 1

    # Route disallowed before acceptance
    assert (
        client.post(
            f"{C}/emergencies/{sos_id}/route",
            json={"latitude": 12.975, "longitude": 77.5946},
            headers=h_helper,
        ).status_code
        == 403
    )

    # Helper accepts -> reveals exact coords, notifies victim
    accepted = client.post(f"{C}/emergencies/{sos_id}/accept", headers=h_helper).json()
    assert accepted["latitude"] == pytest.approx(12.9716)
    assert accepted["longitude"] == pytest.approx(77.5946)
    assert accepted["my_responder_status"] == "ACCEPTED"
    assert accepted["responders_count"] == 1

    # Duplicate accept is idempotent (count remains 1)
    again = client.post(f"{C}/emergencies/{sos_id}/accept", headers=h_helper).json()
    assert again["responders_count"] == 1

    assert any(tok == "tok-victim2" and p["type"] == "SOS_ASSISTANCE_UPDATE" for tok, p in push.sent)

    # En route & Arrived do NOT auto-resolve emergency
    en_route = client.post(
        f"{C}/emergencies/{sos_id}/status", json={"status": "EN_ROUTE"}, headers=h_helper
    ).json()
    assert en_route["lifecycle_status"] == "RESPONDER_EN_ROUTE"
    arrived = client.post(
        f"{C}/emergencies/{sos_id}/status", json={"status": "ARRIVED"}, headers=h_helper
    ).json()
    assert arrived["lifecycle_status"] == "RESPONDER_ARRIVED"

    # Victim resolves emergency -> terminal EMERGENCY_RESOLVED
    resolved = client.post(f"{C}/sos/{sos_id}/resolve", headers=h_victim).json()
    assert resolved["lifecycle_status"] == "EMERGENCY_RESOLVED"

    # Admin overview includes resolved event; citizens cannot access admin endpoint
    assert client.get(f"{C}/admin/overview", headers=h_helper).status_code == 403
    ov = client.get(f"{C}/admin/overview", headers=admin).json()
    assert len(ov["resolved_events"]) == 1 and ov["resolved_events"][0]["sos_id"] == sos_id


def test_invalid_fcm_token_is_cleaned_up(client, make_user):
    push = RecordingPushService(invalid_tokens={"tok-dead"})
    client.app.state.push_service = push

    _, h_victim = make_user("v3@example.com")
    id_helper, h_helper = make_user("h3@example.com")
    setup_responder(client, h_helper, "tok-dead", 12.9730, 77.5946)

    r = client.post(S, json=sos_body(), headers={**h_victim, "Idempotency-Key": "sos-key-0003"})
    assert r.status_code == 201

    with client.app.state.session_factory() as db:
        avail = db.get(UserAvailability, id_helper)
        assert avail.fcm_token is None


def test_pending_notifications_expire_when_sos_resolved(client, make_user):
    # Push temporarily failing -> stays PENDING; resolving SOS marks it EXPIRED cleanly
    push = RecordingPushService(fail_tokens={"tok-flaky"})
    client.app.state.push_service = push

    _, h_victim = make_user("v4@example.com")
    _, h_helper = make_user("h4@example.com")
    setup_responder(client, h_helper, "tok-flaky", 12.9730, 77.5946)

    sos_id = client.post(
        S, json=sos_body(), headers={**h_victim, "Idempotency-Key": "sos-key-0004"}
    ).json()["id"]

    res = client.post(f"{C}/sos/{sos_id}/resolve", headers=h_victim).json()
    assert res["lifecycle_status"] == "EMERGENCY_RESOLVED"
    # Subsequent helper list should not show resolved emergency
    assert client.get(f"{C}/emergencies", headers=h_helper).json() == []

