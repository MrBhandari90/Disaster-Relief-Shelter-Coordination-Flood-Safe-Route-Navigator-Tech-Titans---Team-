from sqlalchemy import func, select

from app.manage import assign_manager, create_admin, seed_demo
from app.models import Shelter, User

BASE = "/api/v1/shelters"


def resources(available, total, version=0):
    return {"expected_version": version, "beds": {"available": available, "total": total}}


def manager_for(client, make_user, shelter_id):
    _, headers = make_user("m@example.com")
    with client.app.state.session_factory() as db:
        assign_manager(db, "m@example.com", shelter_id)
    return headers


def test_citizen_and_anonymous_cannot_create(client, make_user):
    body = {"name": "X", "address": "Y", "latitude": 0, "longitude": 0}
    _, citizen = make_user("c@example.com")
    assert client.post(BASE, json=body).status_code == 401
    assert client.post(BASE, json=body, headers=citizen).status_code == 403


def test_new_shelter_is_closed_with_unreported_resources(client, make_shelter):
    shelter = make_shelter()
    assert shelter["is_open"] is False
    assert shelter["resources"] == {"beds": None, "food": None, "medical": None}
    assert client.get(f"{BASE}/{shelter['id']}").json()["id"] == shelter["id"]
    assert client.get(f"{BASE}/missing").status_code == 404


def test_coordinates_validated(client, admin):
    body = {"name": "X", "address": "Y", "latitude": 91, "longitude": 0}
    assert client.post(BASE, json=body, headers=admin).status_code == 422


def test_manager_updates_only_assigned_shelter(client, make_user, make_shelter):
    mine, other = make_shelter("Mine"), make_shelter("Other")
    headers = manager_for(client, make_user, mine["id"])
    url = f"{BASE}/{mine['id']}"
    assert client.patch(url, json={"contact_phone": "000"}, headers=headers).status_code == 200
    assert client.patch(url, json={"name": "New"}, headers=headers).status_code == 403
    assert client.patch(f"{url}/status", json={"is_open": True}, headers=headers).status_code == 200
    updated = client.patch(f"{url}/resources", json=resources(3, 10), headers=headers)
    assert updated.json()["resources"]["beds"] == {"available": 3, "total": 10}
    assert updated.json()["resources"]["food"] is None
    for path, body in [("", {"contact_phone": "1"}), ("/status", {"is_open": True}),
                       ("/resources", resources(1, 1))]:
        response = client.patch(f"{BASE}/{other['id']}{path}", json=body, headers=headers)
        assert response.status_code == 403, path


def test_resource_validation(client, admin, make_shelter):
    url = f"{BASE}/{make_shelter()['id']}/resources"
    for bad in (resources(-1, 5), resources(6, 5), resources(0, -1), {"expected_version": 0}):
        assert client.patch(url, json=bad, headers=admin).status_code == 422, bad


def test_stale_resource_update_conflicts(client, admin, make_shelter):
    url = f"{BASE}/{make_shelter()['id']}/resources"
    assert client.patch(url, json=resources(5, 5), headers=admin).status_code == 200
    assert client.patch(url, json=resources(4, 5), headers=admin).status_code == 409
    assert client.patch(url, json=resources(4, 5, 1), headers=admin).status_code == 200


def test_pagination_and_status_filter(client, admin, make_shelter):
    ids = [make_shelter(f"S{i}")["id"] for i in range(3)]
    client.patch(f"{BASE}/{ids[0]}/status", json={"is_open": True}, headers=admin)
    page = client.get(BASE, params={"page": 2, "page_size": 2}).json()
    assert (page["total"], len(page["items"])) == (3, 1)
    assert [s["id"] for s in client.get(BASE, params={"is_open": True}).json()["items"]] == [ids[0]]
    assert client.get(BASE, params={"is_open": False}).json()["total"] == 2


def test_management_commands_are_rerunnable(client):
    with client.app.state.session_factory() as db:
        for _ in range(2):
            create_admin(db, "Boss@example.com", "Str0ng-pass-123")
            seed_demo(db)
        assert db.scalar(select(func.count()).select_from(User)) == 1
        shelters = db.scalars(select(Shelter)).all()
        assert len(shelters) == 2
        assert all(s.is_demo and s.name.startswith("[DEMO]") for s in shelters)
