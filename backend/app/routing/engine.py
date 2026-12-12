"""Lowest-cost paths over the road graph. Cost = length x hazard factor."""
from dataclasses import dataclass

import networkx as nx

from app.routing.errors import RouteError
from app.routing.graph import RoadGraph, haversine, segment_id
from app.routing.hazards import Restrictions


@dataclass(frozen=True)
class Path:
    coordinates: list[tuple[float, float]]  # (longitude, latitude)
    distance_m: float
    cost: float
    penalised_segments: int
    segments_used: tuple[str, ...] = ()


def _best_edge(u, v, parallel: dict, restrictions: Restrictions):
    """Cheapest allowed edge from u to v as (cost, data, factor), or None."""
    best = None
    for data in parallel.values():
        segment = segment_id(u, v, data)
        if segment in restrictions.blocked:
            continue
        factor = restrictions.factors.get(segment, 1.0)
        cost = data["length"] * factor
        if best is None or cost < best[0]:
            best = (cost, data, factor)
    return best


def _weight(restrictions: Restrictions):
    # NetworkX treats a weight of None as "edge does not exist".
    def weight(u, v, parallel):
        best = _best_edge(u, v, parallel, restrictions)
        return None if best is None else best[0]

    return weight


def snap(road: RoadGraph, latitude: float, longitude: float, limit_m: float, what: str):
    """what is "origin" or "destination". Returns (node, distance in metres)."""
    node, distance = road.nearest_node(latitude, longitude)
    if distance > limit_m:
        raise RouteError(
            f"{what.upper()}_OUTSIDE_COVERAGE",
            f"The {what} is more than {limit_m:.0f} m from any road in the loaded map area.")
    return node, distance


def shortest_paths(road: RoadGraph, source, restrictions: Restrictions) -> dict:
    """Dijkstra from one node: {target node: node list}. Used to compare many shelters."""
    return nx.single_source_dijkstra_path(road.graph, source, weight=_weight(restrictions))


def find_path(road: RoadGraph, source, target, restrictions: Restrictions) -> list:
    """A* with a great-circle heuristic. It never overestimates, because edges are at
    least as long as the straight line and hazard factors are at least 1."""
    goal_lon, goal_lat = road.point(target)

    def heuristic(node, _):
        lon, lat = road.point(node)
        return 0.99 * float(haversine(lat, lon, goal_lat, goal_lon))

    try:
        return nx.astar_path(road.graph, source, target, heuristic, _weight(restrictions))
    except nx.NetworkXNoPath:
        raise RouteError(
            "NO_ROUTE",
            "No road route to this destination is available with current restrictions.") from None


def describe(road: RoadGraph, nodes: list, restrictions: Restrictions) -> Path:
    coordinates = [road.point(nodes[0])]
    distance = cost = 0.0
    penalised = 0
    used: list[str] = []
    for u, v in zip(nodes, nodes[1:]):
        edge_cost, data, factor = _best_edge(u, v, road.graph[u][v], restrictions)
        used.append(segment_id(u, v, data))
        line = data.get("geometry")
        if line is None:
            coordinates.append(road.point(v))
        else:
            points = [(p[0], p[1]) for p in line.coords]
            lon, lat = road.point(u)

            def gap(p):
                return (p[0] - lon) ** 2 + (p[1] - lat) ** 2

            if gap(points[-1]) < gap(points[0]):
                points.reverse()
            coordinates.extend(points[1:])
        distance += data["length"]
        cost += edge_cost
        penalised += factor > 1
    if len(coordinates) == 1:  # a GeoJSON LineString needs two positions
        coordinates *= 2
    return Path(coordinates, distance, cost, penalised, tuple(used))
