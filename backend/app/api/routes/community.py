"""Community emergency availability, push token registration, responder lifecycle, and routing."""
from datetime import timedelta

from fastapi import APIRouter, BackgroundTasks, Depends, HTTPException, Request
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.api.deps import active_user, require_roles
from app.api.routes.hazards import naive_utc
from app.core.config import Settings
from app.db.session import get_db
from app.models import (
    EmergencyNotification,
    NotificationDeliveryStatus,
    ResponderAssignmentStatus,
    Role,
    SosAlert,
    SosCommunityEvent,
    SosStatus,
    User,
)
from app.routing.service import RouteService
from app.schemas import (
    AdminCommunityOverviewOut,
    AvailabilityOut,
    AvailabilityUpdate,
    NearbyEmergencyDetail,
    NearbyEmergencySummary,
    NotificationConfirmIn,
    ResponderStatusUpdate,
    RouteOut,
    RouteRequest,
    SosCreatorProgressOut,
    SosNote,
    TokenRegistrationIn,
)
from app.services.community import (
    ACTIVE_RESPONDER_STATES,
    TERMINAL_EVENT_STATES,
    accept_emergency_assistance,
    admin_overview,
    availability_out,
    build_emergency_detail,
    cancel_responder_assistance,
    creator_progress,
    dispatch_pending_notifications,
    get_or_create_availability,
    list_my_nearby_emergencies,
    resolve_community_emergency,
    update_responder_progress,
)
from app.services.push import PushService

router = APIRouter(prefix="/community", tags=["community"])
FUTURE_TOLERANCE = timedelta(minutes=5)


def _settings(request: Request) -> Settings:
    return request.app.state.settings


def _push(request: Request) -> PushService:
    return request.app.state.push_service


def _routes(request: Request) -> RouteService:
    return request.app.state.route_service


@router.get("/availability", response_model=AvailabilityOut)
def get_availability(
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
):
    avail = get_or_create_availability(db, user.id)
    db.commit()
    return availability_out(avail)


@router.put("/availability", response_model=AvailabilityOut)
def update_availability(
    body: AvailabilityUpdate,
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
):
    avail = get_or_create_availability(db, user.id)
    now_ts = naive_utc()
    avail.alerts_enabled = body.alerts_enabled
    avail.available_to_assist = body.available_to_assist if body.alerts_enabled else False
    if not body.alerts_enabled:
        # Privacy: revoke stored coordinates immediately when user disables participation.
        avail.latitude = None
        avail.longitude = None
        avail.accuracy_m = None
        avail.location_updated_at = None
    elif body.latitude is not None and body.longitude is not None:
        captured = naive_utc(body.location_captured_at) if body.location_captured_at else now_ts
        if captured > now_ts + FUTURE_TOLERANCE:
            raise HTTPException(422, "location_captured_at is in the future")
        avail.latitude = body.latitude
        avail.longitude = body.longitude
        avail.accuracy_m = body.accuracy_m
        avail.location_updated_at = captured
    avail.updated_at = now_ts
    db.commit()
    db.refresh(avail)
    return availability_out(avail)


@router.put("/fcm-token", response_model=AvailabilityOut)
def register_token(
    body: TokenRegistrationIn,
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
):
    avail = get_or_create_availability(db, user.id)
    now_ts = naive_utc()
    cleaned = (body.fcm_token or "").strip() or None
    avail.fcm_token = cleaned
    avail.token_updated_at = now_ts if cleaned else None
    avail.updated_at = now_ts
    db.commit()
    db.refresh(avail)
    return availability_out(avail)


@router.delete("/fcm-token", response_model=AvailabilityOut)
def revoke_token(
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
):
    avail = get_or_create_availability(db, user.id)
    avail.fcm_token = None
    avail.token_updated_at = None
    avail.updated_at = naive_utc()
    db.commit()
    db.refresh(avail)
    return availability_out(avail)


@router.post("/notifications/confirm")
def confirm_notification(
    body: NotificationConfirmIn,
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
) -> dict[str, str]:
    stmt = select(EmergencyNotification).where(
        EmergencyNotification.recipient_user_id == user.id
    )
    if body.notification_id:
        stmt = stmt.where(EmergencyNotification.id == body.notification_id)
    elif body.sos_id:
        stmt = stmt.where(EmergencyNotification.sos_id == body.sos_id)
    else:
        raise HTTPException(422, "notification_id or sos_id required")
    notif = db.scalar(stmt)
    if notif is None:
        raise HTTPException(404, "Notification not found")
    now_ts = naive_utc()
    if notif.status in (NotificationDeliveryStatus.PENDING, NotificationDeliveryStatus.SENT):
        notif.status = NotificationDeliveryStatus.CONFIRMED_DELIVERED
        notif.confirmed_at = notif.confirmed_at or now_ts
        notif.updated_at = now_ts
        db.commit()
    return {"status": notif.status.value}


@router.get("/emergencies", response_model=list[NearbyEmergencySummary])
def my_emergencies(
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
):
    return list_my_nearby_emergencies(db, user)


@router.get("/emergencies/{sos_id}", response_model=NearbyEmergencyDetail)
def emergency_detail(
    sos_id: str,
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
    settings: Settings = Depends(_settings),
):
    try:
        return build_emergency_detail(db, sos_id, user, settings)
    except PermissionError as exc:
        raise HTTPException(404, str(exc)) from None


@router.post("/emergencies/{sos_id}/accept", response_model=NearbyEmergencyDetail)
def accept_emergency(
    sos_id: str,
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
    settings: Settings = Depends(_settings),
    push_service: PushService = Depends(_push),
):
    try:
        return accept_emergency_assistance(db, sos_id, user, settings, push_service)
    except PermissionError as exc:
        raise HTTPException(404, str(exc)) from None
    except LookupError as exc:
        raise HTTPException(409, str(exc)) from None
    except ValueError as exc:
        raise HTTPException(409, str(exc)) from None


@router.post("/emergencies/{sos_id}/status", response_model=NearbyEmergencyDetail)
def update_status(
    sos_id: str,
    body: ResponderStatusUpdate,
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
    settings: Settings = Depends(_settings),
    push_service: PushService = Depends(_push),
):
    if body.status not in {
        ResponderAssignmentStatus.EN_ROUTE,
        ResponderAssignmentStatus.ARRIVED,
        ResponderAssignmentStatus.UNABLE_TO_ASSIST,
    }:
        raise HTTPException(422, "Allowed responder statuses: EN_ROUTE, ARRIVED, UNABLE_TO_ASSIST")
    try:
        return update_responder_progress(db, sos_id, user, body.status, settings, push_service)
    except PermissionError as exc:
        raise HTTPException(404, str(exc)) from None
    except ValueError as exc:
        raise HTTPException(409, str(exc)) from None


@router.post("/emergencies/{sos_id}/cancel", response_model=NearbyEmergencyDetail)
def cancel_assistance(
    sos_id: str,
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
    settings: Settings = Depends(_settings),
    push_service: PushService = Depends(_push),
):
    try:
        return cancel_responder_assistance(db, sos_id, user, settings, push_service)
    except PermissionError as exc:
        raise HTTPException(404, str(exc)) from None


@router.post("/emergencies/{sos_id}/route", response_model=RouteOut)
def route_to_emergency(
    sos_id: str,
    body: RouteRequest,
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
    settings: Settings = Depends(_settings),
    routes: RouteService = Depends(_routes),
):
    try:
        detail = build_emergency_detail(db, sos_id, user, settings)
    except PermissionError as exc:
        raise HTTPException(404, str(exc)) from None

    if detail.my_responder_status not in ACTIVE_RESPONDER_STATES:
        raise HTTPException(403, "Accept the assistance request before requesting route navigation")
    if detail.lifecycle_status in TERMINAL_EVENT_STATES or detail.expires_at <= naive_utc():
        raise HTTPException(409, "Emergency is no longer active")
    if detail.latitude is None or detail.longitude is None:
        raise HTTPException(404, "Emergency location coordinates are unavailable")

    return routes.to_coordinates(
        latitude=body.latitude,
        longitude=body.longitude,
        dest_lat=detail.latitude,
        dest_lon=detail.longitude,
        target_id=f"sos-{sos_id}",
        target_name="Emergency Location",
        target_address=f"{detail.category.value.title()} · Community Response",
    )


@router.get("/sos/{sos_id}/progress", response_model=SosCreatorProgressOut)
def sos_progress(
    sos_id: str,
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
):
    alert = db.get(SosAlert, sos_id)
    if alert is None:
        raise HTTPException(404, "SOS alert not found")
    if alert.sender_id != user.id and user.role != Role.ADMIN:
        raise HTTPException(404, "SOS alert not found")
    progress = creator_progress(db, sos_id)
    if progress is None:
        raise HTTPException(404, "Community response record not initialized yet")
    return progress


@router.post("/sos/{sos_id}/resolve", response_model=SosCreatorProgressOut)
def resolve_sos(
    sos_id: str,
    body: SosNote | None = None,
    db: Session = Depends(get_db),
    user: User = Depends(active_user),
):
    alert = db.get(SosAlert, sos_id)
    if alert is None:
        raise HTTPException(404, "SOS alert not found")
    if alert.sender_id != user.id and user.role != Role.ADMIN:
        raise HTTPException(404, "SOS alert not found")
    return resolve_community_emergency(db, alert, user, body.note if body else None)


@router.get("/admin/overview", response_model=AdminCommunityOverviewOut)
def get_admin_overview(
    request: Request,
    db: Session = Depends(get_db),
    _: User = Depends(require_roles(Role.ADMIN)),
):
    return admin_overview(db, request.app.state.push_service.is_configured)


@router.post("/admin/dispatch-retries")
def retry_pending_pushes(
    request: Request,
    background_tasks: BackgroundTasks,
    _: User = Depends(require_roles(Role.ADMIN)),
) -> dict[str, str]:
    background_tasks.add_task(
        dispatch_pending_notifications,
        request.app.state.session_factory,
        request.app.state.settings,
        request.app.state.push_service,
    )
    return {"status": "scheduled"}

