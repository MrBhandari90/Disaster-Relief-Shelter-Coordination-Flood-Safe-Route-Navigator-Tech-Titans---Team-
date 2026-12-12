"""Retried (offline-queued) hazard reports must produce exactly one server record."""
from sqlalchemy import func, select

from app.models import HazardEvent, HazardReport
from tests.test_hazards import H, body, client, users, verify  # noqa: F401

KEY = {"Idempotency-Key": "0b7b7f3e-1111-4222-8333-123456789abc"}


def count(client):
    with client.app.state.session_factory() as db:
        return db.scalar(select(func.count()).select_from(HazardReport))


def post(client, headers, key=KEY, **extra):
    return client.post(H, json=body(**extra), headers={**headers, **key})


def test_retry_returns_same_record_even_when_rate_limited(client, users):
    a = users["a"][1]
    first = post(client, a)
    assert first.status_code == 201
    for n in range(2):  # reach the limit of 3
        assert post(client, a, {"Idempotency-Key": f"other-key-{n}"}).status_code == 201
    again = post(client, a)
    assert again.status_code == 200 and again.json()["id"] == first.json()["id"]
    assert count(client) == 3


def test_key_reuse_with_other_content_is_refused(client, users):
    a = users["a"][1]
    post(client, a)
    assert post(client, a, description="Something else entirely").status_code == 409
    assert count(client) == 1


def test_keys_are_scoped_to_the_account(client, users):
    one, two = post(client, users["a"][1]), post(client, users["b"][1])
    assert one.status_code == two.status_code == 201
    assert one.json()["id"] != two.json()["id"]


def test_retry_never_resets_review_state(client, users, admin):
    a = users["a"][1]
    report_id = post(client, a).json()["id"]
    assert verify(client, admin, report_id).status_code == 200
    replay = post(client, a)
    assert replay.status_code == 200 and replay.json()["status"] == "VERIFIED"


def test_bad_key_and_expired_token(client, users):
    assert post(client, users["a"][1], {"Idempotency-Key": "short"}).status_code == 422
    assert post(client, {"Authorization": "Bearer expired"}).status_code == 401
    assert count(client) == 0


def test_observed_time_is_kept_in_history(client, users):
    r = post(client, users["a"][1], observed_at="2026-01-02T03:04:05Z")
    assert r.status_code == 201, r.text
    with client.app.state.session_factory() as db:
        assert "2026-01-02 03:04:05 UTC" in db.scalar(select(HazardEvent.reason))
