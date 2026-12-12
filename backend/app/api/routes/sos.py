"""SOS alerts. Precise location and notes are visible only to the sender and to responders
(currently ADMIN only: no separate responder role exists). Nothing here is public.
Retries are safe: the Idempotency-Key header is unique per sender."""
import re
from datetime import timedelta

from fastapi import APIRouter, BackgroundTasks, Depends, Header, HTTPException, Query, Request, Response
from sqlalchemy import func, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.api.deps import active_user, require_roles
from app.api.routes.hazards import naive_utc
from app.db.session import get_db
from app.models import SOS_TRANSITIONS, Role, SosAlert, SosEvent, SosStatus, User
from app.schemas import (SosCreate, SosEventOut, SosMineOut, SosNote, SosPage,
                         SosResponderOut)
from app.services.community import (
    dispatch_pending_notifications,
    ensure_event_for_sos,
    sync_sos_terminal_state,
)

router = APIRouter(prefix="/sos", tags=["sos"])
KEY = re.compile(r"^[A-Za-z0-9_-]{8,64}$")
STALE_AFTER_S = 300
FUTURE_TOLERANCE = timedelta(minutes=5)
SHARED_FIELDS = ("category", "headcount", "notes", "latitude", "longitude", "accuracy_m",
                 "location_is_last_known")


def responder_view(alert: SosAlert, db: Session | None = None) -> SosResponderOut:
    age = None
    if alert.location_captured_at:
        age = max(0, int((alert.created_at - alert.location_captured_at).total_seconds()))
    name = alert.sender_name
    if not name and db is not None:
        sender = db.get(User, alert.sender_id)
        name = sender.full_name if sender else None
    return SosResponderOut(
        **SosMineOut.model_validate(alert).model_dump(), sender_id=alert.sender_id,
        sender_name=name, location_age_s=age,
        location_stale=age is not None and age > STALE_AFTER_S)


def _same_request(alert: SosAlert, data: SosCreate) -> bool:
    captured = naive_utc(data.location_captured_at) if data.location_captured_at else None
    client_ts = naive_utc(data.client_created_at) if data.client_created_at else None
    return (all(getattr(alert, f) == getattr(data, f) for f in SHARED_FIELDS)
            and alert.location_captured_at == captured
            and alert.client_created_at == client_ts)


@router.post("", response_model=SosMineOut, status_code=201)
def create(data: SosCreate, request: Request, response: Response, background_tasks: BackgroundTasks,
           db: Session = Depends(get_db),
           user: User = Depends(active_user),
           idempotency_key: str = Header(alias="Idempotency-Key", default="")):
    if not KEY.match(idempotency_key):
        raise HTTPException(422, "Idempotency-Key header (8-64 letters, digits, - or _) is required")
    existing = db.scalar(select(SosAlert).where(
        SosAlert.sender_id == user.id, SosAlert.idempotency_key == idempotency_key))
    if existing is None:
        settings = request.app.state.settings
        recent_cutoff = naive_utc() - timedelta(seconds=settings.sos_create_rate_limit_window_s)
        recent_sos_count = db.scalar(
            select(func.count()).select_from(SosAlert).where(
                SosAlert.sender_id == user.id,
                SosAlert.created_at >= recent_cutoff,
            )
        ) or 0
        if recent_sos_count >= settings.sos_create_rate_limit_count:
            raise HTTPException(429, "Too many SOS requests in a short window")
        captured = naive_utc(data.location_captured_at) if data.location_captured_at else None
        if captured and captured > naive_utc() + FUTURE_TOLERANCE:
            raise HTTPException(422, "location_captured_at is in the future")
        client_ts = naive_utc(data.client_created_at) if data.client_created_at else None
        alert = SosAlert(sender_id=user.id, sender_name=user.full_name,
                         idempotency_key=idempotency_key,
                         location_captured_at=captured,
                         client_created_at=client_ts,
                         **data.model_dump(exclude={"location_captured_at", "client_created_at"}))
        db.add(alert)
        try:
            db.flush()
            db.add(SosEvent(alert_id=alert.id, from_status=None,
                            to_status=SosStatus.UNACKNOWLEDGED, actor_id=user.id, note="Received"))
            db.commit()
            db.refresh(alert)
            event, created = ensure_event_for_sos(db, alert, settings)
            if created:
                background_tasks.add_task(
                    dispatch_pending_notifications,
                    request.app.state.session_factory,
                    settings,
                    request.app.state.push_service,
                    event.id,
                )
            return alert
        except IntegrityError:  # a concurrent retry won the race
            db.rollback()
            existing = db.scalar(select(SosAlert).where(
                SosAlert.sender_id == user.id, SosAlert.idempotency_key == idempotency_key))
            if existing is None:
                raise
    if not _same_request(existing, data):
        raise HTTPException(409, "This Idempotency-Key was already used for a different alert")
    response.status_code = 200  # a retry: the original alert, not a new one
    return existing


@router.get("/mine", response_model=list[SosMineOut])
def mine(limit: int = Query(50, ge=1, le=200), db: Session = Depends(get_db),
         user: User = Depends(active_user)):
    return db.scalars(select(SosAlert).where(SosAlert.sender_id == user.id)
                      .order_by(SosAlert.created_at.desc(), SosAlert.id).limit(limit)).all()


@router.get("", response_model=SosPage)
def list_alerts(status: SosStatus | None = None, limit: int = Query(100, ge=1, le=200),
                db: Session = Depends(get_db), _: User = Depends(require_roles(Role.ADMIN))):
    """Responders. Default: alerts that still need action."""
    states = {status} if status else {SosStatus.UNACKNOWLEDGED, SosStatus.ACKNOWLEDGED}
    where = SosAlert.status.in_(states)
    total = db.scalar(select(func.count()).select_from(SosAlert).where(where))
    rows = db.scalars(select(SosAlert).where(where)
                      .order_by(SosAlert.created_at.desc(), SosAlert.id).limit(limit)).all()
    return SosPage(items=[responder_view(r, db) for r in rows], total=total)


def _change(db: Session, alert_id: str, actor: User, target: SosStatus, note: str | None,
            responder: bool) -> SosAlert:
    alert = db.get(SosAlert, alert_id)
    if alert is None or (not responder and alert.sender_id != actor.id):
        raise HTTPException(404, "SOS alert not found")  # do not reveal others' alerts
    if responder and alert.sender_id == actor.id:
        raise HTTPException(403, "You cannot acknowledge or resolve your own alert")
    if target not in SOS_TRANSITIONS[alert.status]:
        raise HTTPException(409, f"A {alert.status.value} alert cannot become {target.value}")
    previous, moment = alert.status, naive_utc()
    changed = db.execute(update(SosAlert).where(
        SosAlert.id == alert.id, SosAlert.status == previous
    ).values(status=target, updated_at=moment)).rowcount
    if not changed:
        db.rollback()
        raise HTTPException(409, "This alert was changed by someone else; reload it")
    db.add(SosEvent(alert_id=alert.id, from_status=previous, to_status=target,
                    actor_id=actor.id, note=note, created_at=moment))
    if target in (SosStatus.RESOLVED, SosStatus.CANCELLED):
        sync_sos_terminal_state(
            db, alert, actor.id, resolved=(target == SosStatus.RESOLVED), note=note
        )
    db.commit()
    db.refresh(alert)
    return alert


@router.post("/{alert_id}/cancel", response_model=SosMineOut)
def cancel(alert_id: str, body: SosNote | None = None, db: Session = Depends(get_db),
           user: User = Depends(active_user)):
    return _change(db, alert_id, user, SosStatus.CANCELLED, body.note if body else None, False)


@router.post("/{alert_id}/acknowledge", response_model=SosResponderOut)
def acknowledge(alert_id: str, body: SosNote | None = None, db: Session = Depends(get_db),
                user: User = Depends(require_roles(Role.ADMIN))):
    return responder_view(
        _change(db, alert_id, user, SosStatus.ACKNOWLEDGED, body.note if body else None, True), db)


@router.post("/{alert_id}/resolve", response_model=SosResponderOut)
def resolve(alert_id: str, body: SosNote | None = None, db: Session = Depends(get_db),
            user: User = Depends(require_roles(Role.ADMIN))):
    return responder_view(
        _change(db, alert_id, user, SosStatus.RESOLVED, body.note if body else None, True), db)


@router.get("/{alert_id}/history", response_model=list[SosEventOut])
def history(alert_id: str, db: Session = Depends(get_db),
            _: User = Depends(require_roles(Role.ADMIN))):
    if db.get(SosAlert, alert_id) is None:
        raise HTTPException(404, "SOS alert not found")
    return db.scalars(select(SosEvent).where(SosEvent.alert_id == alert_id)
                      .order_by(SosEvent.id)).all()
