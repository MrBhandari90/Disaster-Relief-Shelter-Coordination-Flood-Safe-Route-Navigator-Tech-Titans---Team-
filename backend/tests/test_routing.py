import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from app.routing.graph import GraphManager, RoadGraph, is_usable
from app.routing.hazards import HazardStatus, Severity
from tests.routing_fixtures import (NODES, TestHazardProvider, expired, hazard,
                                    build_graph, save_test_graph, sid)

NEAREST = "/api/v1/routes/nearest-shelter"
ORIGIN = {"latitude": 0.0, "longitude": 0.0}  # node 1


@pytest.fixture
def provider():
    return TestHazardProvider()


@pytest.fixture
def client(settings, tmp_path, provider):
    path = tmp_path / "graph" / "test.graphml"
    save_test_graph(path)
    configured = settings.model_copy(update={"graph_path": path, "max_snap_metres": 50})
    with TestClient(create_app(configured, provider), raise_server_exceptions=False) as client:
        yield client


@pytest.fixture
def shelter(client, admin, make_shelter):
    def make(node, name="Test", beds=10, is_open=True):
        lon, lat = NODES[node]
        created = make_shelter(name, latitude=lat, longitude=lon)
        url = f"/api/v1/shelters/{created['id']}"
        if beds is not None:
            body = {"expected_version": 0, "beds": {"available": beds, "total": 100}}
            assert client.patch(f"{url}/resources", json=body, headers=admin).status_code == 200
        client.patch(f"{url}/status", json={"is_open": is_open}, headers=admin)
        return created["id"]

    return make


def route_to(client, shelter_id, **extra):
    return client.post(f"/api/v1/routes/to-shelter/{shelter_id}", json={**ORIGIN, **extra})


def line(*nodes):
    return [list(NODES[n]) for n in nodes]


def test_basic_route_geometry_and_distance(client, shelter):
    body = route_to(client, shelter(3)).json()
    assert body["geometry"] == {"type": "LineString", "coordinates": line(1, 2, 3)}
    assert body["distance_m"] == pytest.approx(222.4, abs=0.5)
    assert body["estimated_duration_s"] == pytest.approx(185, abs=2)
    assert body["safety"]["hazard_penalties_applied"] is False
    assert "does not mean" in body["safety"]["summary"]
    assert body["calculated_at"].endswith("Z")


def test_disconnected_destination_has_no_route(client, shelter):
    response = route_to(client, shelter(7))
    assert (response.status_code, response.json()["code"]) == (422, "NO_ROUTE")
    assert "geometry" not in response.json()


def test_origin_too_far_and_invalid_input(client, shelter):
    shelter(3)
    far = client.post(NEAREST, json={"latitude": 1, "longitude": 1})
    assert far.json()["code"] == "ORIGIN_OUTSIDE_COVERAGE"
    for bad in ({"latitude": 91, "longitude": 0}, {"latitude": 0, "longitude": 181},
                {**ORIGIN, "headcount": 0}, {**ORIGIN, "headcount": "2"},
                {**ORIGIN, "status": "confirmed"}, {**ORIGIN, "weights": {}}):
        assert client.post(NEAREST, json=bad).status_code == 422, bad
    headers = {"Content-Type": "application/json"}
    for literal in ("NaN", "Infinity"):
        content = f'{{"latitude": {literal}, "longitude": 0}}'
        assert client.post(NEAREST, content=content, headers=headers).status_code == 422
    assert client.post(NEAREST, content=" " * 2000, headers=headers).status_code == 413


@pytest.mark.parametrize("severity", [Severity.BLOCKED, Severity.HIGH])
def test_blocked_and_high_severity_are_never_used(client, shelter, provider, severity):
    target = shelter(3)
    provider.hazards = (hazard(severity),)
    for response in (route_to(client, target), client.post(NEAREST, json=ORIGIN)):
        assert response.json()["geometry"]["coordinates"] == line(1, 4, 5, 2, 3)
        assert response.json()["safety"]["hazard_penalties_applied"] is True
    provider.hazards = (hazard(severity, road=(2, 3)),)  # the only road to node 3
    assert route_to(client, target).json()["code"] == "NO_ROUTE"
    assert client.post(NEAREST, json=ORIGIN).json()["code"] == "NO_REACHABLE_SHELTER"


@pytest.mark.parametrize("ignored", [
    hazard(status=HazardStatus.UNVERIFIED), expired(), hazard(active=False)])
def test_unverified_expired_and_inactive_are_ignored(client, shelter, provider, ignored):
    target = shelter(3)
    provider.hazards = (ignored,)
    body = route_to(client, target).json()
    assert body["geometry"]["coordinates"] == line(1, 2, 3)
    assert body["safety"]["hazard_penalties_applied"] is False


def test_low_and_moderate_penalties_use_configured_factor(client, shelter, provider):
    target = shelter(2)  # direct 111 m, detour about 333 m
    provider.hazards = (hazard(Severity.LOW),)  # x1.5: still cheaper to go direct
    body = route_to(client, target).json()
    assert body["geometry"]["coordinates"] == line(1, 2)
    assert body["distance_m"] == pytest.approx(111.2, abs=0.5)  # not inflated
    assert body["safety"]["penalised_segments_on_route"] == 1
    provider.hazards = (hazard(Severity.MODERATE),)  # x3 ties the detour
    client.app.state.route_service.settings.hazard_factor_moderate = 4
    assert route_to(client, target).json()["geometry"]["coordinates"] == line(1, 4, 5, 2)


def test_nearest_is_by_road_not_straight_line(client, shelter, provider):
    crow = shelter(2, "Closer in a straight line")  # 111 m straight, 333 m by road
    by_road = shelter(5, "Closer by road")          # 157 m straight, 222 m by road
    provider.hazards = (hazard(Severity.BLOCKED),)
    assert client.post(NEAREST, json=ORIGIN).json()["shelter_id"] == by_road != crow


def test_closed_and_empty_shelters_are_excluded(client, shelter):
    assert client.post(NEAREST, json=ORIGIN).json()["code"] == "NO_OPEN_SHELTERS"
    closed = shelter(1, "Closed", is_open=False)
    assert client.post(NEAREST, json=ORIGIN).json()["code"] == "NO_OPEN_SHELTERS"
    empty = shelter(1, "Full", beds=0)
    shelter(1, "Unreported", beds=None)
    assert client.post(NEAREST, json=ORIGIN).json()["code"] == "NO_AVAILABLE_BEDS"
    good = shelter(3, "Good")
    assert client.post(NEAREST, json=ORIGIN).json()["shelter_id"] == good
    assert route_to(client, closed).json()["code"] == "SHELTER_CLOSED"
    assert route_to(client, empty, headcount=1).json()["code"] == "INSUFFICIENT_BEDS"
    assert route_to(client, "missing").status_code == 404


def test_headcount_capacity(client, shelter):
    small = shelter(2, "Small", beds=2)
    large = shelter(3, "Large", beds=8)
    pick = lambda n: client.post(NEAREST, json={**ORIGIN, "headcount": n}).json()
    assert pick(2)["shelter_id"] == small
    assert pick(3)["shelter_id"] == large
    assert pick(9)["code"] == "NO_AVAILABLE_BEDS"


def test_failing_hazard_source_returns_no_route(client, shelter, provider):
    shelter(3)
    provider.fail = True
    response = client.post(NEAREST, json=ORIGIN)
    assert (response.status_code, response.json()["code"]) == (503, "HAZARD_DATA_UNAVAILABLE")


def test_default_provider_says_hazard_data_is_unavailable(client, shelter):
    from app.routing.hazards import EmptyHazardProvider
    shelter(3)
    client.app.state.route_service.hazards = EmptyHazardProvider()
    safety = client.post(NEAREST, json=ORIGIN).json()["safety"]
    assert safety["hazard_data"] == "not_connected"
    assert "unavailable" in safety["summary"]


@pytest.mark.parametrize("content", [None, "not a graph"])
def test_missing_or_corrupt_graph(client, tmp_path, content):
    path = tmp_path / "other.graphml"
    if content:
        path.write_text(content)
    client.app.state.route_service.graphs = GraphManager(path)
    response = client.post(NEAREST, json=ORIGIN)
    assert (response.status_code, response.json()["code"]) == (503, "GRAPH_UNAVAILABLE")
    assert str(tmp_path) not in response.text
    assert client.get("/api/v1/routes/status").json()["status"] == "unavailable"


def test_graph_is_loaded_once(client, shelter):
    shelter(3)
    graphs = client.app.state.route_service.graphs
    first = graphs.get()
    client.post(NEAREST, json=ORIGIN)
    assert graphs.get() is first


def test_graph_rules():
    road = RoadGraph(build_graph())
    assert road.segments_near(0.0, 0.0005, 10) == {sid(1, 2)}
    assert is_usable({"highway": "residential"}, "walk")
    assert not is_usable({"highway": "residential", "access": "private"}, "walk")
    assert is_usable({"highway": "path", "access": "no", "foot": "yes"}, "walk")
    assert not is_usable({"highway": "residential", "ford": "yes"}, "drive")
    assert not is_usable({"highway": "footway"}, "drive")
    broken = build_graph()
    broken.edges[1, 2, 0]["length"] = 1.0
    with pytest.raises(ValueError):
        RoadGraph(broken)


def test_curved_edge_geometry_follows_travel_direction():
    from shapely.geometry import LineString

    from app.routing import engine
    from app.routing.hazards import Restrictions
    graph = build_graph()
    bend = LineString([NODES[1], (0.0005, 0.0002), NODES[2]])
    for u, v in ((1, 2), (2, 1)):
        graph.edges[u, v, 0].update(geometry=bend, length=130.0)
    road = RoadGraph(graph)
    path = engine.describe(road, [2, 1], Restrictions())
    assert path.coordinates == [NODES[2], (0.0005, 0.0002), NODES[1]]
