"""Road graph loading, validation and nearest-node lookup.

The graph is a GraphML file written by OSMnx (see import_graph.py): an unprojected
MultiDiGraph with node x (longitude) and y (latitude) and edge length in metres.
"""
import json
import logging
import math
import threading
from pathlib import Path

import networkx as nx
import numpy as np
import osmnx as ox
from shapely import STRtree
from shapely.geometry import LineString as ShapelyLine, box

from app.routing.errors import RouteError

logger = logging.getLogger(__name__)

EARTH_RADIUS_M = 6_371_009  # the radius OSMnx uses for edge lengths
ATTRIBUTION = "Road data © OpenStreetMap contributors (ODbL), https://www.openstreetmap.org/copyright"

_NEVER = {"construction", "proposed", "abandoned", "razed", "raceway", "platform",
          "bus_guideway", "elevator"}
_NOT_WALKABLE = {"motorway", "motorway_link"}
_NOT_DRIVABLE = {"footway", "path", "pedestrian", "steps", "cycleway", "bridleway",
                 "corridor", "track"}


def haversine(lat1, lon1, lat2, lon2):
    """Great-circle distance in metres. Accepts numbers or numpy arrays."""
    lat1, lon1, lat2, lon2 = map(np.radians, (lat1, lon1, lat2, lon2))
    h = (np.sin((lat2 - lat1) / 2) ** 2
         + np.cos(lat1) * np.cos(lat2) * np.sin((lon2 - lon1) / 2) ** 2)
    return 2 * EARTH_RADIUS_M * np.arcsin(np.sqrt(h))


def _values(value) -> set[str]:
    """OSM attributes are a string, or a list after graph simplification."""
    if value is None:
        return set()
    return {str(v) for v in value} if isinstance(value, list) else {str(value)}


def is_usable(data: dict, mode: str) -> bool:
    """Whether an edge may be routed. Unclear restrictions are excluded."""
    highway = _values(data.get("highway"))
    if not highway or highway & (_NEVER | (_NOT_DRIVABLE if mode == "drive" else _NOT_WALKABLE)):
        return False
    # A mapped ford is a road crossing through water.
    if _values(data.get("ford")) - {"no"}:
        return False
    specific = ("foot",) if mode == "walk" else ("motorcar", "motor_vehicle")
    for key in specific:
        value = _values(data.get(key))
        if value & {"no", "private"}:
            return False
        if value & {"yes", "designated", "permissive"}:
            return True
    return not _values(data.get("access")) & {"no", "private"}


def segment_id(u, v, data: dict) -> str:
    """Direction-independent road segment id: "<node>-<node>:<OSM way id>".

    With unsimplified imports these are OSM node and way ids.
    """
    a, b = sorted((u, v))
    return f"{a}-{b}:{'+'.join(sorted(_values(data.get('osmid'))))}"


class RoadGraph:
    def __init__(self, graph: nx.MultiDiGraph, metadata: dict | None = None):
        self.metadata = metadata or {}
        self.mode = self.metadata.get("network_type")  # "walk", "drive" or unknown
        self._validate(graph)
        graph = graph.copy()
        graph.remove_edges_from([
            (u, v, k) for u, v, k, d in graph.edges(keys=True, data=True)
            if not is_usable(d, self.mode or "walk")])
        graph.remove_nodes_from(list(nx.isolates(graph)))
        if not graph.number_of_edges():
            raise ValueError("graph has no usable roads")
        self.graph = graph
        self._nodes = list(graph.nodes)
        self._lat = np.array([graph.nodes[n]["y"] for n in self._nodes])
        self._lon = np.array([graph.nodes[n]["x"] for n in self._nodes])
        self.segment_ids = {segment_id(u, v, d) for u, v, d in graph.edges(data=True)}
        self._segment_coords: dict[str, list[list[float]]] = {}
        edge_geoms: list[ShapelyLine] = []
        edge_records: list[tuple[str, list[tuple[float, float]]]] = []
        for u, v, d in graph.edges(data=True):
            sid = segment_id(u, v, d)
            line = d.get("geometry")
            pts = list(line.coords) if line is not None else [self.point(u), self.point(v)]
            xy_pts = [(float(c[0]), float(c[1])) for c in pts]
            if sid not in self._segment_coords:
                self._segment_coords[sid] = [[p[0], p[1]] for p in xy_pts]
            edge_geoms.append(line if line is not None else ShapelyLine(xy_pts))
            edge_records.append((sid, xy_pts))
        self._edge_records = edge_records
        self._strtree = STRtree(edge_geoms) if edge_geoms else None

    def segment_coordinates(self, seg_id: str) -> list[list[float]] | None:
        return self._segment_coords.get(seg_id)

    @staticmethod
    def _validate(graph) -> None:
        if not isinstance(graph, nx.MultiDiGraph) or not graph.number_of_edges():
            raise ValueError("graph must be a non-empty MultiDiGraph")
        for _, data in graph.nodes(data=True):
            x, y = data.get("x"), data.get("y")
            if not (isinstance(x, (int, float)) and isinstance(y, (int, float))
                    and -180 <= x <= 180 and -90 <= y <= 90):
                raise ValueError("every node needs longitude x and latitude y")
        for u, v, data in graph.edges(data=True):
            length = data.get("length")
            if not (isinstance(length, (int, float)) and math.isfinite(length)):
                raise ValueError("every edge needs a length in metres")
            a, b = graph.nodes[u], graph.nodes[v]
            # Shorter than the straight line is impossible and would break A*.
            if length < 0.99 * haversine(a["y"], a["x"], b["y"], b["x"]) - 0.01:
                raise ValueError("an edge is shorter than the distance between its nodes")

    def nearest_node(self, latitude: float, longitude: float):
        """Returns (node, distance in metres)."""
        distances = haversine(latitude, longitude, self._lat, self._lon)
        index = int(np.argmin(distances))
        return self._nodes[index], float(distances[index])

    def point(self, node) -> tuple[float, float]:
        """(longitude, latitude), the GeoJSON order."""
        data = self.graph.nodes[node]
        return data["x"], data["y"]

    def segment_distances(self, latitude: float, longitude: float, radius_m: float) -> dict[str, float]:
        """Distance in metres from a point to every segment within radius_m.

        Uses a local flat projection, which is accurate for radii of a few kilometres.
        """
        scale = math.radians(1) * EARTH_RADIUS_M
        cos_lat = math.cos(math.radians(latitude))

        def local(lon, lat):
            return (lon - longitude) * scale * cos_lat, (lat - latitude) * scale

        found: dict[str, float] = {}
        if self._strtree is not None:
            deg_lat = radius_m / 110_574.0 + 1e-4
            deg_lon = radius_m / max(1000.0, 111_320.0 * abs(cos_lat)) + 1e-4
            candidate_indices = self._strtree.query(
                box(longitude - deg_lon, latitude - deg_lat, longitude + deg_lon, latitude + deg_lat)
            )
        else:
            candidate_indices = range(len(self._edge_records))

        for idx in candidate_indices:
            key, coords = self._edge_records[int(idx)]
            best = math.inf
            for start, end in zip(coords, coords[1:]):
                (ax, ay), (bx, by) = local(*start[:2]), local(*end[:2])
                dx, dy = bx - ax, by - ay
                size = dx * dx + dy * dy
                t = max(0.0, min(1.0, -(ax * dx + ay * dy) / size)) if size else 0.0
                best = min(best, math.hypot(ax + t * dx, ay + t * dy))
            if best <= radius_m:
                found[key] = min(best, found.get(key, math.inf))
        return found

    def segments_near(self, latitude: float, longitude: float, radius_m: float) -> set[str]:
        """Map a point to the segments within radius_m."""
        return set(self.segment_distances(latitude, longitude, radius_m))


def metadata_path(graph_path: Path) -> Path:
    return graph_path.with_suffix(".meta.json")


class GraphManager:
    """Loads the prepared graph once. Replacing the file needs a server restart."""

    def __init__(self, path: Path):
        self.path = path
        self._lock = threading.Lock()
        self._graph: RoadGraph | None = None
        self._failed: tuple | None = None

    def get(self) -> RoadGraph:
        if self._graph is not None:
            return self._graph
        with self._lock:
            if self._graph is None:
                self._load()
            return self._graph

    def _load(self) -> None:
        if not self.path.is_file():
            raise RouteError("GRAPH_UNAVAILABLE",
                             "Routing is unavailable: no road graph is configured.", 503)
        corrupt = RouteError("GRAPH_UNAVAILABLE",
                             "Routing is unavailable: the road graph could not be loaded.", 503)
        stat = self.path.stat()
        stamp = (stat.st_mtime_ns, stat.st_size)
        if stamp == self._failed:
            raise corrupt
        try:
            sidecar = metadata_path(self.path)
            metadata = json.loads(sidecar.read_text("utf-8")) if sidecar.is_file() else {}
            self._graph = RoadGraph(ox.load_graphml(self.path), metadata)
        except Exception:
            self._failed = stamp
            logger.exception("Could not load the road graph")
            raise corrupt from None
