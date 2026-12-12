"""Nearby emergency detection, persistent FCM dispatch, responder lifecycle, and privacy checks."""
from datetime import datetime, timedelta
import math

from sqlalchemy import func, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session, sessionmaker

from app.api.routes.hazards import naive_utc
from app.core.config import Settings
from app.models import (
    CommunityLifecycleStatus,
    CommunityStatusHistory,
    EmergencyNotification,
    EmergencyResponder,
    HazardReport,
    NotificationDeliveryStatus,
    ReportStatus,
    ResponderAssignmentStatus,
    SosAlert,
    SosCommunityEvent,
    SosEvent,
    SosStatus,
    User,
    UserAvailability,
)
from app.schemas import (
    AdminCommunityEventOut,
    AdminCommunityOverviewOut,
    AvailabilityOut,
    CommunityStatusEventOut,
    CreatorResponderBrief,
    NearbyEmergencyDetail,
    NearbyEmergencySummary,
    SosCreatorProgressOut,
    VerifiedHazardBrief,
)
from app.services.push import PushService

SAFETY_WARNING = (
    "Only provide assistance if it is safe. Do not enter flooded roads, damaged buildings, "
    "electrical hazard zones or other dangerous areas. Contact professional emergency services "
    "when necessary."
)
ACTIVE_RESPONDER_STATES = {
    ResponderAssignmentStatus.ACCEPTED,
    ResponderAssignmentStatus.EN_ROUTE,
    ResponderAssignmentStatus.ARRIVED,
}
TERMINAL_EVENT_STATES = {
    CommunityLifecycleStatus.EMERGENCY_RESOLVED,
    CommunityLifecycleStatus.ASSISTANCE_CANCELLED,
}
MAX_PUSH_ATTEMPTS = 3


def haversine_km(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Great-circle straight-line distance in kilometres (not road travel distance)."""
    r = 6371.0
    p1 = math.radians(lat1)
    p2 = math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2.0 * r * math.asin(min(1.0, math.sqrt(a)))


def get_or_create_availability(db: Session, user_id: str) -> UserAvailability:
    avail = db.get(UserAvailability, user_id)
    if avail is None:
        avail = UserAvailability(user_id=user_id)
        db.add(avail)
        db.flush()
    return avail


def availability_out(avail: UserAvailability) -> AvailabilityOut:
    return AvailabilityOut(
        alerts_enabled=avail.alerts_enabled,
        available_to_assist=avail.available_to_assist,
        has_location=avail.latitude is not None and avail.longitude is not None,
        has_fcm_token=bool(avail.fcm_token),
        location_updated_at=avail.location_updated_at,
        accuracy_m=avail.accuracy_m,
    )


def find_eligible_nearby_users(
    db: Session,
    alert: SosAlert,
    settings: Settings,
    event_id: str,
    ref_time: datetime,
) -> list[tuple[UserAvailability, float]]:
    if alert.latitude is None or alert.longitude is None:
        return []
    cutoff = ref_time - timedelta(seconds=settings.nearby_location_freshness_s)
    rate_cutoff = ref_time - timedelta(seconds=settings.nearby_rate_limit_window_s)

    already_notified = set(
        db.scalars(
            select(EmergencyNotification.recipient_user_id).where(
                EmergencyNotification.event_id == event_id
            )
        ).all()
    )

    recent_counts = dict(
        db.execute(
            select(EmergencyNotification.recipient_user_id, func.count())
            .where(
                EmergencyNotification.created_at >= rate_cutoff,
                EmergencyNotification.status.in_(
                    [NotificationDeliveryStatus.SENT, NotificationDeliveryStatus.CONFIRMED_DELIVERED]
                ),
            )
            .group_by(EmergencyNotification.recipient_user_id)
        ).all()
    )

    rows = db.scalars(
        select(UserAvailability)
        .join(User, User.id == UserAvailability.user_id)
        .where(
            User.is_active.is_(True),
            UserAvailability.user_id != alert.sender_id,
            UserAvailability.alerts_enabled.is_(True),
            UserAvailability.latitude.is_not(None),
            UserAvailability.longitude.is_not(None),
            UserAvailability.fcm_token.is_not(None),
            UserAvailability.location_updated_at.is_not(None),
            UserAvailability.location_updated_at >= cutoff,
        )
    ).all()

    candidates: list[tuple[UserAvailability, float]] = []
    for avail in rows:
        if not (avail.fcm_token or "").strip():
            continue
        if avail.user_id in already_notified:
            continue
        if avail.accuracy_m is not None and avail.accuracy_m > settings.nearby_max_accuracy_m:
            continue
        if recent_counts.get(avail.user_id, 0) >= settings.nearby_rate_limit_count:
            continue
        dist = haversine_km(alert.latitude, alert.longitude, avail.latitude, avail.longitude)
        if dist <= settings.nearby_radius_km:
            candidates.append((avail, round(dist, 3)))

    candidates.sort(key=lambda pair: (pair[1], pair[0].user_id))
    return candidates[: settings.nearby_max_notifications_per_sos]


def ensure_event_for_sos(
    db: Session,
    alert: SosAlert,
    settings: Settings,
) -> tuple[SosCommunityEvent, bool]:
    """Create the community event and pending notification records once per SOS ID."""
    existing = db.scalar(select(SosCommunityEvent).where(SosCommunityEvent.sos_id == alert.id))
    if existing is not None:
        return existing, False

    now_ts = naive_utc()
    event = SosCommunityEvent(
        sos_id=alert.id,
        lifecycle_status=CommunityLifecycleStatus.SOS_RECEIVED,
        expires_at=now_ts + timedelta(hours=settings.nearby_event_ttl_hours),
    )
    db.add(event)
    try:
        db.flush()
    except IntegrityError:
        db.rollback()
        existing = db.scalar(select(SosCommunityEvent).where(SosCommunityEvent.sos_id == alert.id))
        if existing is None:
            raise
        return existing, False

    db.add(
        CommunityStatusHistory(
            event_id=event.id,
            from_status=None,
            to_status=CommunityLifecycleStatus.SOS_RECEIVED,
            actor_id=alert.sender_id,
            note="SOS stored on server",
            created_at=now_ts,
        )
    )

    if alert.status not in (SosStatus.RESOLVED, SosStatus.CANCELLED):
        eligible = find_eligible_nearby_users(db, alert, settings, event.id, now_ts)
        event.eligible_count = len(eligible)
        for avail, dist_km in eligible:
            db.add(
                EmergencyNotification(
                    event_id=event.id,
                    sos_id=alert.id,
                    recipient_user_id=avail.user_id,
                    distance_km=dist_km,
                    status=NotificationDeliveryStatus.PENDING,
                    created_at=now_ts,
                    updated_at=now_ts,
                )
            )
    db.commit()
    db.refresh(event)
    return event, True


def dispatch_pending_notifications(
    session_factory: sessionmaker,
    settings: Settings,
    push_service: PushService,
    event_id: str | None = None,
) -> int:
    """Deliver persisted PENDING push notifications safely, with deduplication & invalid-token cleanup."""
    now_ts = naive_utc()
    processed = 0
    with session_factory() as db:
        stmt = select(EmergencyNotification, SosCommunityEvent, SosAlert).join(
            SosCommunityEvent, SosCommunityEvent.id == EmergencyNotification.event_id
        ).join(
            SosAlert, SosAlert.id == EmergencyNotification.sos_id
        ).where(
            EmergencyNotification.status == NotificationDeliveryStatus.PENDING
        )
        if event_id is not None:
            stmt = stmt.where(EmergencyNotification.event_id == event_id)
        rows = db.execute(stmt).all()

        for notif, event, alert in rows:
            if (
                event.lifecycle_status in TERMINAL_EVENT_STATES
                or alert.status in (SosStatus.RESOLVED, SosStatus.CANCELLED)
                or event.expires_at <= now_ts
            ):
                notif.status = NotificationDeliveryStatus.EXPIRED
                notif.last_error = "Emergency ended before notification delivery"
                notif.updated_at = now_ts
                continue

            if notif.attempts >= MAX_PUSH_ATTEMPTS:
                notif.status = NotificationDeliveryStatus.FAILED
                notif.updated_at = now_ts
                continue

            avail = db.get(UserAvailability, notif.recipient_user_id)
            token = (avail.fcm_token or "").strip() if avail else ""
            if not token or not avail or not avail.alerts_enabled:
                notif.status = NotificationDeliveryStatus.FAILED
                notif.last_error = "Recipient alerts disabled or push token unavailable"
                notif.updated_at = now_ts
                continue

            notif.attempts += 1
            event.notification_attempts += 1
            processed += 1

            # Lock-screen safe payload: NEVER includes exact coordinates, name, phone, or notes.
            payload = {
                "type": "NEARBY_SOS",
                "sos_id": notif.sos_id,
                "event_id": notif.event_id,
                "notification_id": notif.id,
                "distance_km": f"{notif.distance_km:.2f}",
                "created_at": alert.created_at.isoformat() + "Z",
            }
            res = push_service.send_data(token, payload, priority="high")
            notif.updated_at = now_ts
            if res.ok:
                notif.status = NotificationDeliveryStatus.SENT
                notif.provider_message_id = res.message_id
                notif.last_error = None
                if event.lifecycle_status == CommunityLifecycleStatus.SOS_RECEIVED:
                    prev = event.lifecycle_status
                    event.lifecycle_status = CommunityLifecycleStatus.NEARBY_USERS_NOTIFIED
                    event.updated_at = now_ts
                    db.add(
                        CommunityStatusHistory(
                            event_id=event.id,
                            from_status=prev,
                            to_status=CommunityLifecycleStatus.NEARBY_USERS_NOTIFIED,
                            actor_id=alert.sender_id,
                            note="Nearby user push notification sent",
                            created_at=now_ts,
                        )
                    )
            else:
                notif.last_error = res.error or "Push delivery failed"
                if res.permanent_invalid_token and avail is not None:
                    avail.fcm_token = None
                    avail.token_updated_at = now_ts
                    notif.status = NotificationDeliveryStatus.FAILED
                elif notif.attempts >= MAX_PUSH_ATTEMPTS:
                    notif.status = NotificationDeliveryStatus.FAILED
                # Otherwise leave PENDING for retry if transient or credentials get configured later.

        db.commit()
    return processed


def notify_sos_creator(
    db: Session,
    event: SosCommunityEvent,
    alert: SosAlert,
    push_service: PushService,
) -> None:
    avail = db.get(UserAvailability, alert.sender_id)
    token = (avail.fcm_token or "").strip() if avail else ""
    if not token:
        return
    res = push_service.send_data(
        token,
        {
            "type": "SOS_ASSISTANCE_UPDATE",
            "sos_id": alert.id,
            "event_id": event.id,
            "lifecycle_status": event.lifecycle_status.value,
            "responders_count": str(event.accepted_count),
        },
        priority="high",
    )
    if not res.ok and res.permanent_invalid_token and avail is not None:
        avail.fcm_token = None
        avail.token_updated_at = naive_utc()


def sync_sos_terminal_state(db: Session, alert: SosAlert, actor_id: str, resolved: bool, note: str | None) -> None:
    event = db.scalar(select(SosCommunityEvent).where(SosCommunityEvent.sos_id == alert.id))
    if event is None:
        return
    now_ts = naive_utc()
    target = (
        CommunityLifecycleStatus.EMERGENCY_RESOLVED
        if resolved
        else CommunityLifecycleStatus.ASSISTANCE_CANCELLED
    )
    if event.lifecycle_status != target:
        prev = event.lifecycle_status
        event.lifecycle_status = target
        event.updated_at = now_ts
        db.add(
            CommunityStatusHistory(
                event_id=event.id,
                from_status=prev,
                to_status=target,
                actor_id=actor_id,
                note=note or ("Emergency marked resolved" if resolved else "SOS cancelled"),
                created_at=now_ts,
            )
        )
    pending = db.scalars(
        select(EmergencyNotification).where(
            EmergencyNotification.event_id == event.id,
            EmergencyNotification.status == NotificationDeliveryStatus.PENDING,
        )
    ).all()
    for n in pending:
        n.status = NotificationDeliveryStatus.EXPIRED
        n.last_error = "Emergency closed"
        n.updated_at = now_ts


def _require_authorized_responder_access(
    db: Session,
    sos_id: str,
    user: User,
) -> tuple[SosAlert, SosCommunityEvent, EmergencyNotification | None, EmergencyResponder | None]:
    alert = db.get(SosAlert, sos_id)
    event = db.scalar(select(SosCommunityEvent).where(SosCommunityEvent.sos_id == sos_id))
    if alert is None or event is None:
        raise PermissionError("Emergency not found")
    notif = db.scalar(
        select(EmergencyNotification).where(
            EmergencyNotification.event_id == event.id,
            EmergencyNotification.recipient_user_id == user.id,
        )
    )
    resp = db.scalar(
        select(EmergencyResponder).where(
            EmergencyResponder.event_id == event.id,
            EmergencyResponder.responder_user_id == user.id,
        )
    )
    if notif is None and resp is None:
        raise PermissionError("Not authorized for this emergency")
    return alert, event, notif, resp


def build_emergency_detail(
    db: Session,
    sos_id: str,
    user: User,
    settings: Settings,
) -> NearbyEmergencyDetail:
    alert, event, notif, resp = _require_authorized_responder_access(db, sos_id, user)
    now_ts = naive_utc()
    is_expired = (
        event.lifecycle_status in TERMINAL_EVENT_STATES
        or alert.status in (SosStatus.RESOLVED, SosStatus.CANCELLED)
        or event.expires_at <= now_ts
    )
    if notif is not None and notif.status in (NotificationDeliveryStatus.PENDING, NotificationDeliveryStatus.SENT) and not is_expired:
        notif.status = NotificationDeliveryStatus.CONFIRMED_DELIVERED
        notif.confirmed_at = notif.confirmed_at or now_ts
        notif.updated_at = now_ts
        db.commit()

    accepted_active = resp is not None and resp.status in ACTIVE_RESPONDER_STATES and not is_expired
    age_s = (
        max(0, int((now_ts - alert.location_captured_at).total_seconds()))
        if alert.location_captured_at
        else None
    )

    user_avail = db.get(UserAvailability, user.id)
    dist_km = notif.distance_km if notif else (resp.distance_km if resp and resp.distance_km is not None else 0.0)
    if (
        alert.latitude is not None
        and alert.longitude is not None
        and user_avail is not None
        and user_avail.latitude is not None
        and user_avail.longitude is not None
    ):
        dist_km = round(haversine_km(user_avail.latitude, user_avail.longitude, alert.latitude, alert.longitude), 3)

    hazards: list[VerifiedHazardBrief] = []
    if alert.latitude is not None and alert.longitude is not None and not is_expired:
        h_rows = db.scalars(
            select(HazardReport).where(
                HazardReport.status == ReportStatus.VERIFIED,
                (HazardReport.expires_at.is_(None)) | (HazardReport.expires_at > now_ts),
            )
        ).all()
        for h in h_rows:
            hd = haversine_km(alert.latitude, alert.longitude, h.latitude, h.longitude)
            if hd <= settings.nearby_radius_km + 1.0:
                hazards.append(
                    VerifiedHazardBrief(
                        id=h.id,
                        category=h.category,
                        severity=h.severity,
                        description=h.description,
                        latitude=h.latitude,
                        longitude=h.longitude,
                        distance_km=round(hd, 3),
                    )
                )
        hazards.sort(key=lambda x: x.distance_km)

    approx_lat = round(alert.latitude, 2) if (alert.latitude is not None and not is_expired) else None
    approx_lon = round(alert.longitude, 2) if (alert.longitude is not None and not is_expired) else None
    exact_lat = alert.latitude if accepted_active else None
    exact_lon = alert.longitude if accepted_active else None

    return NearbyEmergencyDetail(
        sos_id=alert.id,
        event_id=event.id,
        category=alert.category,
        headcount=alert.headcount,
        notes=alert.notes if not is_expired else None,
        distance_km=dist_km,
        location_freshness_s=age_s,
        location_stale=age_s is not None and age_s > settings.nearby_location_freshness_s,
        location_is_last_known=alert.location_is_last_known,
        approx_latitude=approx_lat,
        approx_longitude=approx_lon,
        latitude=exact_lat,
        longitude=exact_lon,
        responders_count=event.accepted_count,
        max_responders=settings.nearby_max_responders_per_sos,
        lifecycle_status=event.lifecycle_status,
        my_responder_status=resp.status if resp else None,
        accepted_at=resp.accepted_at if resp else None,
        created_at=alert.created_at,
        expires_at=event.expires_at,
        safety_warning=SAFETY_WARNING,
        nearby_verified_hazards=hazards[:20],
    )


def list_my_nearby_emergencies(db: Session, user: User) -> list[NearbyEmergencySummary]:
    now_ts = naive_utc()
    rows = db.execute(
        select(EmergencyNotification, SosCommunityEvent, SosAlert)
        .join(SosCommunityEvent, SosCommunityEvent.id == EmergencyNotification.event_id)
        .join(SosAlert, SosAlert.id == EmergencyNotification.sos_id)
        .where(
            EmergencyNotification.recipient_user_id == user.id,
            SosCommunityEvent.expires_at > now_ts,
            SosCommunityEvent.lifecycle_status.notin_(TERMINAL_EVENT_STATES),
            SosAlert.status.notin_([SosStatus.RESOLVED, SosStatus.CANCELLED]),
        )
        .order_by(SosAlert.created_at.desc())
    ).all()

    items: list[NearbyEmergencySummary] = []
    for notif, event, alert in rows:
        resp = db.scalar(
            select(EmergencyResponder).where(
                EmergencyResponder.event_id == event.id,
                EmergencyResponder.responder_user_id == user.id,
            )
        )
        if resp is not None and resp.status in {
            ResponderAssignmentStatus.UNABLE_TO_ASSIST,
            ResponderAssignmentStatus.CANCELLED,
        }:
            continue
        items.append(
            NearbyEmergencySummary(
                sos_id=alert.id,
                event_id=event.id,
                category=alert.category,
                headcount=alert.headcount,
                distance_km=notif.distance_km,
                lifecycle_status=event.lifecycle_status,
                my_responder_status=resp.status if resp else None,
                responders_count=event.accepted_count,
                created_at=alert.created_at,
                expires_at=event.expires_at,
            )
        )
    return items


def accept_emergency_assistance(
    db: Session,
    sos_id: str,
    user: User,
    settings: Settings,
    push_service: PushService,
) -> NearbyEmergencyDetail:
    alert, event, notif, existing = _require_authorized_responder_access(db, sos_id, user)
    if alert.sender_id == user.id:
        raise ValueError("Cannot respond to your own SOS")
    now_ts = naive_utc()
    if (
        event.lifecycle_status in TERMINAL_EVENT_STATES
        or alert.status in (SosStatus.RESOLVED, SosStatus.CANCELLED)
        or event.expires_at <= now_ts
    ):
        raise ValueError("Emergency is no longer active")

    if existing is not None and existing.status in ACTIVE_RESPONDER_STATES:
        return build_emergency_detail(db, sos_id, user, settings)

    active_count = db.scalar(
        select(func.count())
        .select_from(EmergencyResponder)
        .where(
            EmergencyResponder.event_id == event.id,
            EmergencyResponder.status.in_(ACTIVE_RESPONDER_STATES),
        )
    ) or 0
    if active_count >= settings.nearby_max_responders_per_sos:
        raise LookupError("Responder limit already reached for this emergency")

    dist_km = notif.distance_km if notif else None
    if existing is None:
        resp = EmergencyResponder(
            event_id=event.id,
            sos_id=alert.id,
            responder_user_id=user.id,
            responder_name=user.full_name,
            status=ResponderAssignmentStatus.ACCEPTED,
            distance_km=dist_km,
            accepted_at=now_ts,
            updated_at=now_ts,
        )
        db.add(resp)
    else:
        existing.status = ResponderAssignmentStatus.ACCEPTED
        existing.accepted_at = now_ts
        existing.updated_at = now_ts

    event.accepted_count = active_count + 1
    if event.lifecycle_status in (
        CommunityLifecycleStatus.SOS_RECEIVED,
        CommunityLifecycleStatus.NEARBY_USERS_NOTIFIED,
        CommunityLifecycleStatus.ASSISTANCE_CANCELLED,
    ):
        prev = event.lifecycle_status
        event.lifecycle_status = CommunityLifecycleStatus.ASSISTANCE_OFFERED
        event.updated_at = now_ts
        db.add(
            CommunityStatusHistory(
                event_id=event.id,
                from_status=prev,
                to_status=CommunityLifecycleStatus.ASSISTANCE_OFFERED,
                actor_id=user.id,
                note="Nearby user accepted to assist",
                created_at=now_ts,
            )
        )
    db.commit()
    notify_sos_creator(db, event, alert, push_service)
    db.commit()
    return build_emergency_detail(db, sos_id, user, settings)


def update_responder_progress(
    db: Session,
    sos_id: str,
    user: User,
    new_status: ResponderAssignmentStatus,
    settings: Settings,
    push_service: PushService,
) -> NearbyEmergencyDetail:
    alert, event, _, resp = _require_authorized_responder_access(db, sos_id, user)
    now_ts = naive_utc()
    if event.lifecycle_status in TERMINAL_EVENT_STATES or event.expires_at <= now_ts:
        raise ValueError("Emergency is no longer active")

    if new_status == ResponderAssignmentStatus.UNABLE_TO_ASSIST:
        if resp is None:
            resp = EmergencyResponder(
                event_id=event.id,
                sos_id=alert.id,
                responder_user_id=user.id,
                responder_name=user.full_name,
                status=ResponderAssignmentStatus.UNABLE_TO_ASSIST,
                accepted_at=now_ts,
                updated_at=now_ts,
            )
            db.add(resp)
        else:
            resp.status = ResponderAssignmentStatus.UNABLE_TO_ASSIST
            resp.updated_at = now_ts
    else:
        if resp is None or resp.status not in ACTIVE_RESPONDER_STATES:
            raise ValueError("Accept the emergency before updating responder travel status")
        resp.status = new_status
        resp.updated_at = now_ts

    active_count = db.scalar(
        select(func.count())
        .select_from(EmergencyResponder)
        .where(
            EmergencyResponder.event_id == event.id,
            EmergencyResponder.status.in_(ACTIVE_RESPONDER_STATES),
        )
    ) or 0
    event.accepted_count = active_count

    prev = event.lifecycle_status
    target = prev
    note = None
    if new_status == ResponderAssignmentStatus.EN_ROUTE:
        target = CommunityLifecycleStatus.RESPONDER_EN_ROUTE
        note = "Responder is en route"
    elif new_status == ResponderAssignmentStatus.ARRIVED:
        # Never automatically resolve when responder arrives.
        target = CommunityLifecycleStatus.RESPONDER_ARRIVED
        note = "Responder arrived at scene"
    elif new_status == ResponderAssignmentStatus.UNABLE_TO_ASSIST and active_count == 0 and prev in {
        CommunityLifecycleStatus.ASSISTANCE_OFFERED,
        CommunityLifecycleStatus.RESPONDER_EN_ROUTE,
        CommunityLifecycleStatus.RESPONDER_ARRIVED,
    }:
        target = CommunityLifecycleStatus.ASSISTANCE_CANCELLED
        note = "Responder unable to assist"

    if target != prev:
        event.lifecycle_status = target
        event.updated_at = now_ts
        db.add(
            CommunityStatusHistory(
                event_id=event.id,
                from_status=prev,
                to_status=target,
                actor_id=user.id,
                note=note,
                created_at=now_ts,
            )
        )
    db.commit()
    notify_sos_creator(db, event, alert, push_service)
    db.commit()
    return build_emergency_detail(db, sos_id, user, settings)


def cancel_responder_assistance(
    db: Session,
    sos_id: str,
    user: User,
    settings: Settings,
    push_service: PushService,
) -> NearbyEmergencyDetail:
    alert, event, _, resp = _require_authorized_responder_access(db, sos_id, user)
    if resp is None or resp.status not in ACTIVE_RESPONDER_STATES:
        return build_emergency_detail(db, sos_id, user, settings)
    now_ts = naive_utc()
    resp.status = ResponderAssignmentStatus.CANCELLED
    resp.updated_at = now_ts
    db.flush()

    active_count = db.scalar(
        select(func.count())
        .select_from(EmergencyResponder)
        .where(
            EmergencyResponder.event_id == event.id,
            EmergencyResponder.status.in_(ACTIVE_RESPONDER_STATES),
        )
    ) or 0
    event.accepted_count = active_count
    if active_count == 0 and event.lifecycle_status not in TERMINAL_EVENT_STATES:
        prev = event.lifecycle_status
        event.lifecycle_status = CommunityLifecycleStatus.ASSISTANCE_CANCELLED
        event.updated_at = now_ts
        db.add(
            CommunityStatusHistory(
                event_id=event.id,
                from_status=prev,
                to_status=CommunityLifecycleStatus.ASSISTANCE_CANCELLED,
                actor_id=user.id,
                note="Volunteer responder cancelled assistance",
                created_at=now_ts,
            )
        )
    db.commit()
    notify_sos_creator(db, event, alert, push_service)
    db.commit()
    return build_emergency_detail(db, sos_id, user, settings)


def creator_progress(db: Session, sos_id: str) -> SosCreatorProgressOut | None:
    event = db.scalar(select(SosCommunityEvent).where(SosCommunityEvent.sos_id == sos_id))
    if event is None:
        return None
    notifs = db.scalars(
        select(EmergencyNotification).where(EmergencyNotification.event_id == event.id)
    ).all()
    sent_count = sum(
        1
        for n in notifs
        if n.status in (NotificationDeliveryStatus.SENT, NotificationDeliveryStatus.CONFIRMED_DELIVERED)
    )
    confirmed_count = sum(1 for n in notifs if n.status == NotificationDeliveryStatus.CONFIRMED_DELIVERED)
    failed_count = sum(1 for n in notifs if n.status == NotificationDeliveryStatus.FAILED)

    responders = db.scalars(
        select(EmergencyResponder)
        .where(
            EmergencyResponder.event_id == event.id,
            EmergencyResponder.status.in_(ACTIVE_RESPONDER_STATES),
        )
        .order_by(EmergencyResponder.accepted_at.asc())
    ).all()
    history = db.scalars(
        select(CommunityStatusHistory)
        .where(CommunityStatusHistory.event_id == event.id)
        .order_by(CommunityStatusHistory.id.asc())
    ).all()
    return SosCreatorProgressOut(
        sos_id=event.sos_id,
        event_id=event.id,
        lifecycle_status=event.lifecycle_status,
        eligible_count=event.eligible_count,
        notification_attempts=event.notification_attempts,
        sent_count=sent_count,
        confirmed_delivery_count=confirmed_count,
        failed_count=failed_count,
        accepted_responders_count=len(responders),
        responders=[
            CreatorResponderBrief(
                responder_name=r.responder_name,
                status=r.status,
                accepted_at=r.accepted_at,
                updated_at=r.updated_at,
                verification_note="Community volunteer (not verified emergency personnel)",
            )
            for r in responders
        ],
        status_history=[CommunityStatusEventOut.model_validate(h) for h in history],
        expires_at=event.expires_at,
    )


def resolve_community_emergency(db: Session, alert: SosAlert, actor: User, note: str | None = None) -> SosCreatorProgressOut:
    now_ts = naive_utc()
    if alert.status in (SosStatus.UNACKNOWLEDGED, SosStatus.ACKNOWLEDGED):
        prev_sos = alert.status
        alert.status = SosStatus.RESOLVED
        alert.updated_at = now_ts
        db.add(
            SosEvent(
                alert_id=alert.id,
                from_status=prev_sos,
                to_status=SosStatus.RESOLVED,
                actor_id=actor.id,
                note=note or "Resolved via community emergency status",
                created_at=now_ts,
            )
        )
    sync_sos_terminal_state(db, alert, actor.id, resolved=True, note=note)
    db.commit()
    progress = creator_progress(db, alert.id)
    assert progress is not None
    return progress


def admin_overview(db: Session, push_configured: bool) -> AdminCommunityOverviewOut:
    rows = db.execute(
        select(SosCommunityEvent, SosAlert)
        .join(SosAlert, SosAlert.id == SosCommunityEvent.sos_id)
        .order_by(SosCommunityEvent.created_at.desc())
        .limit(100)
    ).all()
    active_events: list[AdminCommunityEventOut] = []
    resolved_events: list[AdminCommunityEventOut] = []
    for event, alert in rows:
        notifs = db.scalars(
            select(EmergencyNotification).where(EmergencyNotification.event_id == event.id)
        ).all()
        sent_count = sum(
            1
            for n in notifs
            if n.status in (NotificationDeliveryStatus.SENT, NotificationDeliveryStatus.CONFIRMED_DELIVERED)
        )
        confirmed_count = sum(1 for n in notifs if n.status == NotificationDeliveryStatus.CONFIRMED_DELIVERED)
        dto = AdminCommunityEventOut(
            event_id=event.id,
            sos_id=alert.id,
            sender_name=alert.sender_name,
            category=alert.category,
            sos_status=alert.status,
            lifecycle_status=event.lifecycle_status,
            latitude=alert.latitude,
            longitude=alert.longitude,
            eligible_count=event.eligible_count,
            notification_attempts=event.notification_attempts,
            sent_count=sent_count,
            confirmed_delivery_count=confirmed_count,
            accepted_responders_count=event.accepted_count,
            created_at=event.created_at,
            updated_at=event.updated_at,
            expires_at=event.expires_at,
        )
        if event.lifecycle_status == CommunityLifecycleStatus.EMERGENCY_RESOLVED or alert.status == SosStatus.RESOLVED:
            resolved_events.append(dto)
        else:
            active_events.append(dto)
    return AdminCommunityOverviewOut(
        active_events=active_events,
        resolved_events=resolved_events,
        push_configured=push_configured,
    )

