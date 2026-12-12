"""Hazard reports: submission, map listing, own history and administrator review.

Visibility: everyone sees active VERIFIED reports. Signed-in users also see PENDING ones
(unconfirmed, never used for routing) unless hazard_show_pending is off. Only the reporter
and administrators can read a report that is not public. Reporter identity is exposed only
to administrators, and only as an opaque id.
"""
import re
from datetime import datetime, timedelta, timezone

from fastapi import (
    APIRouter,
    Depends,
    Header,
    HTTPException,
    Query,
    Request,
    Response,
    WebSocket,
    WebSocketDisconnect,
)
from fastapi.security import HTTPAuthorizationCredentials
from sqlalchemy import func, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.api.deps import active_user, bearer, require_roles
from app.core.security import read_token
from app.db.session import get_db
from app.models import (TRANSITIONS, HazardCategory, HazardEvent, HazardReport, HazardSubmission,
                        ReportStatus, Role, User, now)
from app.routing.db_hazards import current_revision
from app.schemas import (AdminHazardOut, HazardCreate, HazardEventOut, HazardList, HazardOut,
                         MyHazardList, MyHazardOut, OptionalReasonBody, ReasonBody, VerifyBody)

router = APIRouter(prefix="/hazards", tags=["hazards"])
MAX_LIST = 500
KEY = re.compile(r"^[A-Za-z0-9_-]{8,64}$")
CONTENT = ("category", "severity", "description", "latitude", "longitude")


def naive_utc(value: datetime | None = None) -> datetime:
    """SQLite keeps no time zone; all stored times are UTC."""
    value = value or now()
    return value.astimezone(timezone.utc).replace(tzinfo=None) if value.tzinfo else value


def optional_user(request: Request, credentials: HTTPAuthorizationCredentials | None = Depends(bearer),
                  db: Session = Depends(get_db)) -> User | None:
    if credentials is None:
        return None
    secret = request.app.state.settings.jwt_secret.get_secret_value()
    user_id = read_token(credentials.credentials, secret)
    user = db.get(User, user_id) if user_id else None
    if user is None:
        raise HTTPException(401, "Not authenticated", {"WWW-Authenticate": "Bearer"})
    return user if user.is_active else None


def sweep_expired(db: Session) -> None:
    """Move VERIFIED reports past their expiry time to EXPIRED, with a history entry."""
    moment = naive_utc()
    due = db.scalars(select(HazardReport).where(
        HazardReport.status == ReportStatus.VERIFIED, HazardReport.expires_at <= moment)).all()
    for report in due:
        changed = db.execute(update(HazardReport).where(
            HazardReport.id == report.id, HazardReport.status == ReportStatus.VERIFIED
        ).values(status=ReportStatus.EXPIRED, updated_at=moment)).rowcount
        if changed:
            db.add(HazardEvent(report_id=report.id, from_status=ReportStatus.VERIFIED,
                               to_status=ReportStatus.EXPIRED, actor_id=None,
                               reason="Validity period ended", created_at=moment))
    if due:
        db.commit()


def _replay(db: Session, user: User, key: str, data: HazardCreate) -> HazardReport | None:
    """The report already stored under this user's key, or None."""
    seen = db.get(HazardSubmission, (user.id, key))
    if seen is None:
        return None
    report = db.get(HazardReport, seen.report_id)
    if any(getattr(report, f) != getattr(data, f) for f in CONTENT):
        raise HTTPException(409, "This Idempotency-Key was already used for a different report")
    return report


def _publish_hazard_event(request: Request, db: Session, report: HazardReport, event_type: str) -> None:
    hub = getattr(request.app.state, "hazard_hub", None)
    if hub is None:
        return
    provider = getattr(getattr(request.app.state, "route_service", None), "hazards", None)
    seg_fn = getattr(provider, "segments_for_report", None)
    segment_ids = seg_fn(report) if callable(seg_fn) else []
    updated = report.updated_at
    if updated.tzinfo is None:
        updated = updated.replace(tzinfo=timezone.utc)
    hub.publish_sync({
        "event_type": event_type,
        "hazard_id": report.id,
        "hazard_status": report.status.value,
        "category": report.category.value,
        "severity": report.severity.value,
        "latitude": report.latitude,
        "longitude": report.longitude,
        "segment_ids": segment_ids,
        "revision": current_revision(db),
        "updated_at": updated.isoformat().replace("+00:00", "Z"),
    })


@router.websocket("/ws")
async def hazard_stream(websocket: WebSocket):
    """Authenticated real-time hazard stream for active navigation and map screens."""
    raw_auth = websocket.query_params.get("token") or websocket.headers.get("authorization", "")
    token = raw_auth.removeprefix("Bearer ").strip()
    secret = websocket.app.state.settings.jwt_secret.get_secret_value()
    user_id = read_token(token, secret) if token else None
    session_factory = websocket.app.state.session_factory
    with session_factory() as db:
        user = db.get(User, user_id) if user_id else None
        if user is None or not user.is_active:
            await websocket.close(code=4401)
            return
        rev = current_revision(db)

    hub = websocket.app.state.hazard_hub
    await hub.connect(websocket)
    try:
        await websocket.send_json({
            "event_type": "CONNECTED",
            "revision": rev,
            "updated_at": now().isoformat().replace("+00:00", "Z"),
        })
        while True:
            msg = await websocket.receive_text()
            if msg == "ping":
                await websocket.send_json({"event_type": "PONG"})
    except WebSocketDisconnect:
        pass
    finally:
        hub.disconnect(websocket)


@router.post("", status_code=201, response_model=MyHazardOut)
def submit(data: HazardCreate, request: Request, response: Response, db: Session = Depends(get_db),
           user: User = Depends(active_user),
           idempotency_key: str | None = Header(alias="Idempotency-Key", default=None)):
    if idempotency_key is not None:
        if not KEY.match(idempotency_key):
            raise HTTPException(422, "Idempotency-Key must be 8-64 letters, digits, - or _")
        # Checked before the rate limit: a retry creates nothing.
        if existing := _replay(db, user, idempotency_key, data):
            response.status_code = 200
            return existing
    settings = request.app.state.settings
    window = timedelta(seconds=settings.hazard_rate_limit_window_s)
    recent = db.scalar(select(func.count()).select_from(HazardReport).where(
        HazardReport.reporter_id == user.id, HazardReport.created_at > naive_utc() - window))
    if recent >= settings.hazard_rate_limit_count:
        raise HTTPException(429, "Too many hazard reports. Please try again later.",
                            {"Retry-After": str(settings.hazard_rate_limit_window_s)})
    report = HazardReport(reporter_id=user.id, status=ReportStatus.PENDING,
                          **data.model_dump(include=set(CONTENT)))
    db.add(report)
    db.flush()
    note = "Submitted"
    if data.observed_at:
        note += f"; observed on device at {naive_utc(data.observed_at):%Y-%m-%d %H:%M:%S} UTC"
    db.add(HazardEvent(report_id=report.id, from_status=None, to_status=ReportStatus.PENDING,
                       actor_id=user.id, reason=note))
    if idempotency_key is not None:
        db.add(HazardSubmission(reporter_id=user.id, idempotency_key=idempotency_key,
                                report_id=report.id))
    try:
        db.commit()
    except IntegrityError:  # a concurrent retry won the race
        db.rollback()
        if idempotency_key and (existing := _replay(db, user, idempotency_key, data)):
            response.status_code = 200
            return existing
        raise
    _publish_hazard_event(request, db, report, "HAZARD_PENDING")
    return report


@router.get("", response_model=HazardList)
def list_hazards(
    request: Request,
    min_lat: float = Query(ge=-90, le=90, allow_inf_nan=False),
    max_lat: float = Query(ge=-90, le=90, allow_inf_nan=False),
    min_lon: float = Query(ge=-180, le=180, allow_inf_nan=False),
    max_lon: float = Query(ge=-180, le=180, allow_inf_nan=False),
    status: ReportStatus | None = None,
    category: HazardCategory | None = None,
    limit: int = Query(200, ge=1, le=MAX_LIST),
    db: Session = Depends(get_db),
    user: User | None = Depends(optional_user),
):
    """Reports inside a map viewport. A viewport crossing the 180th meridian is not supported."""
    if min_lat > max_lat or min_lon > max_lon:
        raise HTTPException(422, "Viewport minimum must not exceed its maximum")
    settings = request.app.state.settings
    is_admin = user is not None and user.role == Role.ADMIN
    allowed = {ReportStatus.VERIFIED}
    if user is not None and settings.hazard_show_pending:
        allowed.add(ReportStatus.PENDING)
    if is_admin:
        allowed = set(ReportStatus)
    if status is not None:
        if status not in allowed:
            raise HTTPException(403, "Not permitted to list reports with this status")
        allowed = {status}
    sweep_expired(db)
    where = [HazardReport.status.in_(allowed),
             HazardReport.latitude.between(min_lat, max_lat),
             HazardReport.longitude.between(min_lon, max_lon)]
    if category is not None:
        where.append(HazardReport.category == category)
    total = db.scalar(select(func.count()).select_from(HazardReport).where(*where))
    rows = db.scalars(select(HazardReport).where(*where)
                      .order_by(HazardReport.created_at.desc(), HazardReport.id)
                      .limit(limit)).all()
    return HazardList(items=[HazardOut.model_validate(r) for r in rows], total=total,
                      truncated=total > len(rows), revision=current_revision(db))


@router.get("/revision")
def revision(db: Session = Depends(get_db)) -> dict[str, str]:
    """Cheap change check for clients: compare with the revision of the data they hold."""
    sweep_expired(db)
    return {"revision": current_revision(db)}


@router.get("/mine", response_model=MyHazardList)
def my_reports(limit: int = Query(100, ge=1, le=MAX_LIST), db: Session = Depends(get_db),
               user: User = Depends(active_user)):
    sweep_expired(db)
    where = HazardReport.reporter_id == user.id
    total = db.scalar(select(func.count()).select_from(HazardReport).where(where))
    rows = db.scalars(select(HazardReport).where(where)
                      .order_by(HazardReport.created_at.desc(), HazardReport.id).limit(limit)).all()
    return MyHazardList(items=[MyHazardOut.model_validate(r) for r in rows], total=total)


def load(db: Session, report_id: str) -> HazardReport:
    report = db.get(HazardReport, report_id)
    if report is None:
        raise HTTPException(404, "Hazard report not found")
    return report


@router.get("/{report_id}", response_model=AdminHazardOut | MyHazardOut | HazardOut)
def get_report(report_id: str, request: Request, db: Session = Depends(get_db),
               user: User | None = Depends(optional_user)):
    sweep_expired(db)
    report = load(db, report_id)
    is_admin = user is not None and user.role == Role.ADMIN
    if is_admin:
        return AdminHazardOut.model_validate({**_columns(report)})
    if user is not None and report.reporter_id == user.id:
        return MyHazardOut.model_validate(report)
    visible = report.status == ReportStatus.VERIFIED or (
        report.status == ReportStatus.PENDING and user is not None
        and request.app.state.settings.hazard_show_pending)
    if not visible:
        raise HTTPException(404, "Hazard report not found")  # do not reveal that it exists
    return HazardOut.model_validate(report)


def _columns(report: HazardReport) -> dict:
    return {c.key: getattr(report, c.key) for c in HazardReport.__table__.columns}


@router.get("/{report_id}/history", response_model=list[HazardEventOut])
def history(report_id: str, db: Session = Depends(get_db),
            _: User = Depends(require_roles(Role.ADMIN))):
    load(db, report_id)
    return db.scalars(select(HazardEvent).where(HazardEvent.report_id == report_id)
                      .order_by(HazardEvent.id)).all()


def transition(db: Session, report_id: str, reviewer: User, target: ReportStatus,
               reason: str | None, expires_at: datetime | None = None,
               check_self: bool = True) -> HazardReport:
    sweep_expired(db)
    report = load(db, report_id)
    if check_self and report.reporter_id == reviewer.id:
        raise HTTPException(403, "You cannot verify or reject your own report")
    if target not in TRANSITIONS[report.status]:
        raise HTTPException(409, f"A {report.status.value} report cannot become {target.value}")
    moment, previous = naive_utc(), report.status
    # Conditional update: of two concurrent reviews, only one wins.
    changed = db.execute(update(HazardReport).where(
        HazardReport.id == report.id, HazardReport.status == previous
    ).values(status=target, reviewed_by=reviewer.id, reviewed_at=moment, review_reason=reason,
             expires_at=expires_at, updated_at=moment)).rowcount
    if not changed:
        db.rollback()
        raise HTTPException(409, "This report was changed by someone else; reload it")
    db.add(HazardEvent(report_id=report.id, from_status=previous, to_status=target,
                       actor_id=reviewer.id, reason=reason, created_at=moment))
    db.commit()
    db.refresh(report)
    return report


@router.post("/{report_id}/verify", response_model=AdminHazardOut)
def verify(report_id: str, request: Request, body: VerifyBody | None = None,
           db: Session = Depends(get_db), admin: User = Depends(require_roles(Role.ADMIN))):
    hours = (body.valid_for_hours if body and body.valid_for_hours
             else request.app.state.settings.hazard_verified_ttl_hours)
    expires = naive_utc() + timedelta(hours=hours)
    report = transition(db, report_id, admin, ReportStatus.VERIFIED,
                        body.note if body else None, expires)
    _publish_hazard_event(request, db, report, "HAZARD_CONFIRMED")
    return AdminHazardOut.model_validate(_columns(report))


@router.post("/{report_id}/reject", response_model=AdminHazardOut)
def reject(report_id: str, request: Request, body: ReasonBody, db: Session = Depends(get_db),
           admin: User = Depends(require_roles(Role.ADMIN))):
    report = transition(db, report_id, admin, ReportStatus.REJECTED, body.reason)
    _publish_hazard_event(request, db, report, "HAZARD_REJECTED")
    return AdminHazardOut.model_validate(_columns(report))


@router.post("/{report_id}/expire", response_model=AdminHazardOut)
def expire(report_id: str, request: Request, body: OptionalReasonBody | None = None,
           db: Session = Depends(get_db), admin: User = Depends(require_roles(Role.ADMIN))):
    reason = (body.reason if body else None) or "Expired by administrator"
    report = transition(db, report_id, admin, ReportStatus.EXPIRED, reason,
                        expires_at=naive_utc(), check_self=False)
    _publish_hazard_event(request, db, report, "HAZARD_RESOLVED")
    return AdminHazardOut.model_validate(_columns(report))


@router.post("/{report_id}/resolve", response_model=AdminHazardOut)
def resolve(report_id: str, request: Request, body: OptionalReasonBody | None = None,
            db: Session = Depends(get_db), admin: User = Depends(require_roles(Role.ADMIN))):
    reason = (body.reason if body else None) or "Resolved by administrator"
    report = transition(db, report_id, admin, ReportStatus.EXPIRED, reason,
                        expires_at=naive_utc(), check_self=False)
    _publish_hazard_event(request, db, report, "HAZARD_RESOLVED")
    return AdminHazardOut.model_validate(_columns(report))
