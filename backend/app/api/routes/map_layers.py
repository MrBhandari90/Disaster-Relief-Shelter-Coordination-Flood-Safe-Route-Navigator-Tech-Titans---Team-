"""Disaster map layers: admin-verified Safe Zones and verified OSM Blocked Roads."""
from fastapi import APIRouter, Depends, HTTPException, Query, Request
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.api.deps import active_user, require_roles
from app.api.routes.hazards import naive_utc
from app.db.session import get_db
from app.models import Role, SafeZone, User
from app.routing.errors import RouteError
from app.routing.service import RouteService
from app.schemas import (
    BlockedRoadList,
    BlockedRoadOut,
    SafeZoneCreate,
    SafeZoneList,
    SafeZoneOut,
    SafeZoneUpdate,
)

router = APIRouter(tags=["map-layers"])


def _routes(request: Request) -> RouteService:
    return request.app.state.route_service


@router.get("/safe-zones", response_model=SafeZoneList)
def list_safe_zones(
    min_lat: float = Query(-90.0, ge=-90, le=90),
    max_lat: float = Query(90.0, ge=-90, le=90),
    min_lon: float = Query(-180.0, ge=-180, le=180),
    max_lon: float = Query(180.0, ge=-180, le=180),
    include_inactive: bool = Query(False),
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
):
    stmt = select(SafeZone).where(
        SafeZone.latitude.between(min_lat, max_lat),
        SafeZone.longitude.between(min_lon, max_lon),
    )
    if not (include_inactive and user.role == Role.ADMIN):
        stmt = stmt.where(SafeZone.is_active.is_(True), SafeZone.is_verified.is_(True))
    rows = db.scalars(stmt.order_by(SafeZone.name)).all()
    items = [SafeZoneOut.model_validate(r) for r in rows]
    return SafeZoneList(items=items, total=len(items))


@router.post("/safe-zones", response_model=SafeZoneOut, status_code=201)
def create_safe_zone(
    body: SafeZoneCreate,
    db: Session = Depends(get_db),
    admin: User = Depends(require_roles(Role.ADMIN)),
):
    now_ts = naive_utc()
    zone = SafeZone(
        name=body.name,
        description=body.description,
        latitude=body.latitude,
        longitude=body.longitude,
        radius_m=body.radius_m,
        accessibility=body.accessibility,
        is_verified=True,
        is_active=True,
        is_demo=body.is_demo,
        verified_by=admin.id,
        verified_at=now_ts,
        updated_at=now_ts,
    )
    db.add(zone)
    db.commit()
    db.refresh(zone)
    return SafeZoneOut.model_validate(zone)


@router.patch("/safe-zones/{zone_id}", response_model=SafeZoneOut)
def update_safe_zone(
    zone_id: str,
    body: SafeZoneUpdate,
    db: Session = Depends(get_db),
    admin: User = Depends(require_roles(Role.ADMIN)),
):
    zone = db.get(SafeZone, zone_id)
    if zone is None:
        raise HTTPException(404, "Safe zone not found")
    changes = body.model_dump(exclude_unset=True)
    for field, value in changes.items():
        setattr(zone, field, value)
    now_ts = naive_utc()
    zone.verified_by = admin.id
    zone.verified_at = now_ts
    zone.updated_at = now_ts
    db.commit()
    db.refresh(zone)
    return SafeZoneOut.model_validate(zone)


@router.delete("/safe-zones/{zone_id}", response_model=SafeZoneOut)
def deactivate_safe_zone(
    zone_id: str,
    db: Session = Depends(get_db),
    admin: User = Depends(require_roles(Role.ADMIN)),
):
    zone = db.get(SafeZone, zone_id)
    if zone is None:
        raise HTTPException(404, "Safe zone not found")
    zone.is_active = False
    zone.verified_by = admin.id
    zone.updated_at = naive_utc()
    db.commit()
    db.refresh(zone)
    return SafeZoneOut.model_validate(zone)


@router.get("/roads/blocked", response_model=BlockedRoadList)
def list_blocked_roads(
    min_lat: float = Query(-90.0, ge=-90, le=90),
    max_lat: float = Query(90.0, ge=-90, le=90),
    min_lon: float = Query(-180.0, ge=-180, le=180),
    max_lon: float = Query(180.0, ge=-180, le=180),
    _: User = Depends(active_user),
    routes: RouteService = Depends(_routes),
):
    provider = routes.hazards
    matched_fn = getattr(provider, "matched_road_segments", None)
    if matched_fn is None:
        return BlockedRoadList(items=[], total=0, graph_available=False)
    try:
        raw = matched_fn()
    except RouteError:
        return BlockedRoadList(items=[], total=0, graph_available=False)
    filtered = []
    for entry in raw:
        if any(min_lon <= lon <= max_lon and min_lat <= lat <= max_lat for lon, lat in entry["coordinates"]):
            filtered.append(BlockedRoadOut.model_validate(entry))
    return BlockedRoadList(items=filtered, total=len(filtered), graph_available=True)

