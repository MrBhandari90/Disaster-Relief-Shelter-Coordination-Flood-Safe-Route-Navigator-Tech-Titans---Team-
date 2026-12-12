"""Prepare the road graph. Run from backend/:

  python -m app.routing.import_graph --bbox WEST SOUTH EAST NORTH   (downloads OSM data)
  python -m app.routing.import_graph --xml extract.osm[.bz2]        (no internet needed)
"""
import argparse
import json
import sys
from datetime import date, datetime, timezone
from pathlib import Path

import osmnx as ox

from app.core.config import Settings
from app.routing.graph import ATTRIBUTION, RoadGraph, metadata_path

MAX_SIDE_DEGREES = 0.25  # roughly 25 km: a town, not a region


def prepare(raw, mode: str):
    """Keep usable roads and the largest part in which every node reaches every other."""
    raw.remove_edges_from([(u, v, k) for u, v, k, d in raw.edges(keys=True, data=True)
                           if "length" not in d])
    road = RoadGraph(raw, {"network_type": mode})
    return ox.truncate.largest_component(road.graph, strongly=True)


def main() -> None:
    parser = argparse.ArgumentParser(prog="python -m app.routing.import_graph")
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--bbox", nargs=4, type=float, metavar=("WEST", "SOUTH", "EAST", "NORTH"))
    source.add_argument("--xml", type=Path, help="local OSM XML extract")
    parser.add_argument("--network-type", choices=("walk", "drive"), default="walk")
    parser.add_argument("--source-date", type=date.fromisoformat,
                        help="date of the --xml extract, YYYY-MM-DD")
    parser.add_argument("--output", type=Path, help="default: RESQ_GRAPH_PATH")
    args = parser.parse_args()
    output = args.output or Settings().graph_path
    mode = args.network_type

    # Keep the tags that the access and ford rules read.
    ox.settings.useful_tags_way = sorted(
        set(ox.settings.useful_tags_way) | {"foot", "motor_vehicle", "motorcar", "ford"})
    # Unsimplified: every OSM vertex stays a node, so snapping is precise and
    # segment ids are OSM node ids.
    try:
        if args.bbox:
            west, south, east, north = args.bbox
            if not (-180 <= west < east <= 180 and -90 <= south < north <= 90):
                sys.exit("Error: give the bounding box as WEST SOUTH EAST NORTH")
            if max(east - west, north - south) > MAX_SIDE_DEGREES:
                sys.exit(f"Error: each side must be at most {MAX_SIDE_DEGREES} degrees")
            raw = ox.graph_from_bbox((west, south, east, north), network_type=mode,
                                     simplify=False, retain_all=True)
            described = {"source": "OpenStreetMap via Overpass API", "bbox": args.bbox,
                         "source_date": date.today().isoformat()}
        else:
            raw = ox.graph_from_xml(args.xml, bidirectional=mode == "walk",
                                    simplify=False, retain_all=True)
            described = {
                "source": f"OpenStreetMap extract {args.xml.name}",
                "bbox": None,
                "source_date": args.source_date.isoformat() if args.source_date else None}
        graph = prepare(raw, mode)
    except Exception as error:
        sys.exit(f"Error: could not build the road graph ({type(error).__name__}: {error}).\n"
                 "A valid OpenStreetMap extract is required. Use --bbox with internet access, "
                 "or --xml with a downloaded .osm file. No substitute data is generated.")

    lons = [d["x"] for _, d in graph.nodes(data=True)]
    lats = [d["y"] for _, d in graph.nodes(data=True)]
    metadata = {**described, "network_type": mode, "attribution": ATTRIBUTION,
                "imported_at": datetime.now(timezone.utc).isoformat(),
                "covered_bbox": [min(lons), min(lats), max(lons), max(lats)],
                "nodes": graph.number_of_nodes(), "edges": graph.number_of_edges()}
    output.parent.mkdir(parents=True, exist_ok=True)
    ox.save_graphml(graph, output)
    metadata_path(output).write_text(json.dumps(metadata, indent=2), "utf-8")
    print(f"Saved {metadata['nodes']} nodes, {metadata['edges']} edges to {output}")


if __name__ == "__main__":
    main()
