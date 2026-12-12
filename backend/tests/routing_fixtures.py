"""TEST-ONLY synthetic roads and hazards. Not OpenStreetMap data and not real places.

Layout (about 111 m per 0.001 degree):

      4 ----- 5          4-5 is the top of a detour
      |       |
      1 ----- 2 ----- 3           6 === 7  (disconnected from the rest)
"""
from datetime import datetime, timedelta, timezone

import networkx as nx
import osmnx as ox

from app.routing.graph import haversine, segment_id
from app.routing.hazards import Hazard, HazardSnapshot, HazardStatus, Severity

NODES = {1: (0.0, 0.0), 2: (0.001, 0.0), 3: (0.002, 0.0), 4: (0.0, 0.001),
         5: (0.001, 0.001), 6: (0.02, 0.0), 7: (0.021, 0.0)}  # (lon, lat)
ROADS = {(1, 2): 101, (2, 3): 102, (1, 4): 103, (4, 5): 104, (5, 2): 105, (6, 7): 106}


def build_graph() -> nx.MultiDiGraph:
    graph = nx.MultiDiGraph(crs="epsg:4326")
    for node, (x, y) in NODES.items():
        graph.add_node(node, x=x, y=y)
    for (u, v), way in ROADS.items():
        length = float(haversine(NODES[u][1], NODES[u][0], NODES[v][1], NODES[v][0]))
        for a, b in ((u, v), (v, u)):
            graph.add_edge(a, b, osmid=way, length=length, highway="residential")
    return graph


def save_test_graph(path):
    path.parent.mkdir(parents=True, exist_ok=True)
    ox.save_graphml(build_graph(), path)
    path.with_suffix(".meta.json").write_text(
        '{"network_type": "walk", "source": "TEST FIXTURE, not real roads"}')


def sid(u, v) -> str:
    return segment_id(u, v, {"osmid": ROADS.get((u, v), ROADS.get((v, u)))})


def hazard(severity=Severity.BLOCKED, road=(1, 2), status=HazardStatus.CONFIRMED, **extra):
    return Hazard("TEST-HAZARD", status, severity, frozenset({sid(*road)}), **extra)


def expired(severity=Severity.BLOCKED):
    return hazard(severity, expires_at=datetime.now(timezone.utc) - timedelta(minutes=1))


class TestHazardProvider:
    __test__ = False

    def __init__(self):
        self.hazards: tuple = ()
        self.fail = False

    def snapshot(self):
        if self.fail:
            raise OSError("test failure")
        return HazardSnapshot(self.hazards, connected=True)
