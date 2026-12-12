"""Shelter selection and route responses."""
import logging
from dataclasses import dataclass

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import Settings
from app.models import ResourceType, Shelter, now
from app.routing import engine
from app.routing.errors import RouteError
from app.routing.graph import ATTRIBUTION, GraphManager, RoadGraph
from app.routing.hazards import HazardProvider, HazardSnapshot, Restrictions, build_restrictions
from app.schemas import GraphInfo, LineString, RouteOut, RouteSafety

logger = logging.getLogger(__name__)

WALK_METRES_PER_SECOND = 1.2  # ordinary dry-road walking; not a flood-condition speed
WARNING = ("Route guidance is based on the latest hazard information available to ResQ. "
           "Conditions may change. Follow local authorities and avoid visibly dangerous areas. "
           "Never walk or drive into floodwater. This app does not replace emergency services "
           "or official evacuation instructions.")


@dataclass
class Context:
    road: RoadGraph
    snapshot: HazardSnapshot
    restrictions: Restrictions


def beds_available(shelter: Shelter) -> int | None:
    return next((r.available for r in shelter.inventory if r.type == ResourceType.BEDS), None)


class RouteService:
    def __init__(self, settings: Settings, graphs: GraphManager, hazards: HazardProvider):
        self.settings, self.graphs, self.hazards = settings, graphs, hazards

    def _context(self) -> Context:
        road = self.graphs.get()
        try:
            snapshot = self.hazards.snapshot()
        except Exception:
            # A connected source that fails may be hiding confirmed blocks.
            logger.exception("Hazard provider failed")
            raise RouteError("HAZARD_DATA_UNAVAILABLE",
                             "Hazard information cannot be read, so no route is offered.",
                             503) from None
        restrictions = build_restrictions(
            snapshot, road.segment_ids, now(),
            self.settings.hazard_factor_low, self.settings.hazard_factor_moderate)
        return Context(road, snapshot, restrictions)

    def _snap(self, road, latitude, longitude, what):
        return engine.snap(road, latitude, longitude, self.settings.max_snap_metres, what)

    def nearest_shelter(self, db: Session, latitude: float, longitude: float,
                        headcount: int | None) -> RouteOut:
        context = self._context()
        origin, origin_gap = self._snap(context.road, latitude, longitude, "origin")
        open_shelters = db.scalars(
            select(Shelter).where(Shelter.is_open).order_by(Shelter.id)).all()
        if not open_shelters:
            raise RouteError("NO_OPEN_SHELTERS", "No shelters are currently marked open.", 404)
        needed = headcount or 1
        eligible = [s for s in open_shelters if (beds_available(s) or 0) >= needed]
        if not eligible:
            raise RouteError("NO_AVAILABLE_BEDS",
                             f"No open shelter reports at least {needed} available bed(s).", 404)

        paths = engine.shortest_paths(context.road, origin, context.restrictions)
        candidates = []
        for shelter in eligible:
            try:
                target, gap = self._snap(
                    context.road, shelter.latitude, shelter.longitude, "destination")
            except RouteError:
                continue
            if target in paths:
                path = engine.describe(context.road, paths[target], context.restrictions)
                candidates.append((path.cost, shelter.id, shelter, path, gap))
        if not candidates:
            raise RouteError("NO_REACHABLE_SHELTER",
                             "No suitable shelter can be reached on the loaded road map "
                             "with current restrictions.", 404)
        _, _, shelter, path, gap = min(candidates, key=lambda c: c[:2])
        return self._response(context, shelter, path, origin_gap, gap)

    def to_shelter(self, db: Session, shelter_id: str, latitude: float, longitude: float,
                   headcount: int | None) -> RouteOut:
        shelter = db.get(Shelter, shelter_id)
        if shelter is None:
            raise RouteError("SHELTER_NOT_FOUND", "Shelter not found", 404)
        if not shelter.is_open:
            raise RouteError("SHELTER_CLOSED", "This shelter is marked closed.", 409)
        if (beds_available(shelter) or 0) < (headcount or 1):
            raise RouteError("INSUFFICIENT_BEDS",
                             "This shelter does not report enough available beds.", 409)
        context = self._context()
        origin, origin_gap = self._snap(context.road, latitude, longitude, "origin")
        target, gap = self._snap(
            context.road, shelter.latitude, shelter.longitude, "destination")
        nodes = engine.find_path(context.road, origin, target, context.restrictions)
        path = engine.describe(context.road, nodes, context.restrictions)
        return self._response(context, shelter, path, origin_gap, gap)

    def to_coordinates(
        self,
        latitude: float,
        longitude: float,
        dest_lat: float,
        dest_lon: float,
        target_id: str,
        target_name: str = "Emergency Location",
        target_address: str = "Authorized SOS incident area",
    ) -> RouteOut:
        """Compute a hazard-aware route between two coordinates using the existing road engine."""
        context = self._context()
        origin, origin_gap = self._snap(context.road, latitude, longitude, "origin")
        target, gap = self._snap(context.road, dest_lat, dest_lon, "destination")
        nodes = engine.find_path(context.road, origin, target, context.restrictions)
        path = engine.describe(context.road, nodes, context.restrictions)
        pseudo_shelter = Shelter(
            id=target_id,
            name=target_name,
            address=target_address,
            latitude=dest_lat,
            longitude=dest_lon,
            is_open=True,
            is_demo=False,
        )
        return self._response(context, pseudo_shelter, path, origin_gap, gap)

    def _response(self, context: Context, shelter: Shelter, path: engine.Path,
                  origin_gap: float, destination_gap: float) -> RouteOut:
        if set(path.segments_used) & context.restrictions.blocked:
            raise RouteError(
                "NO_ROUTE",
                "No road route to this destination is available with current restrictions.",
            )
        walking = context.road.mode == "walk"
        snapshot, restrictions = context.snapshot, context.restrictions
        if not snapshot.connected:
            summary = ("Hazard data is unavailable: no hazard source is connected, so this "
                       "route has not been checked against any hazard.")
        elif not restrictions.applied_hazards:
            summary = ("No confirmed hazards are on record for this map. This does not mean "
                       "the area has been inspected or is free of hazards.")
        else:
            summary = (f"{restrictions.applied_hazards} confirmed hazard(s) were taken into "
                       f"account. This route uses {path.penalised_segments} road segment(s) "
                       "with a recorded low or moderate hazard.")
        if snapshot.unmatched:
            summary += (f" {snapshot.unmatched} verified hazard report(s) could not be matched "
                        "to a single road segment and were NOT applied to this route.")
        beds = beds_available(shelter)
        if not beds:
            summary += " This shelter does not report any available bed."
        meta = context.road.metadata
        return RouteOut(
            shelter_id=shelter.id, shelter_name=shelter.name, shelter_address=shelter.address,
            is_open=shelter.is_open, is_demo=shelter.is_demo, available_beds=beds,
            latitude=shelter.latitude, longitude=shelter.longitude,
            distance_m=round(path.distance_m, 1),
            estimated_duration_s=(round(path.distance_m / WALK_METRES_PER_SECOND)
                                  if walking else None),
            duration_basis="Walking at 1.2 m/s on dry roads" if walking else None,
            travel_mode=context.road.mode,
            geometry=LineString(coordinates=path.coordinates),
            origin_snap_m=round(origin_gap, 1), destination_snap_m=round(destination_gap, 1),
            calculated_at=now(),
            safety=RouteSafety(
                summary=summary, warning=WARNING,
                hazard_data="connected" if snapshot.connected else "not_connected",
                hazard_data_updated_at=snapshot.updated_at,
                hazard_revision=snapshot.revision,
                unmatched_hazards=snapshot.unmatched,
                hazard_penalties_applied=bool(restrictions.blocked or restrictions.factors),
                penalised_segments_on_route=path.penalised_segments),
            graph=GraphInfo(source=meta.get("source"), source_date=meta.get("source_date"),
                            attribution=ATTRIBUTION),
            segment_ids=list(path.segments_used))
