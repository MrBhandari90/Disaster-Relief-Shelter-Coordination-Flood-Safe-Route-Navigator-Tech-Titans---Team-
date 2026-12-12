import enum
import uuid
from datetime import datetime, timezone

from sqlalchemy import CheckConstraint, ForeignKey, Index, String, UniqueConstraint
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.db.base import Base


def now() -> datetime:
    return datetime.now(timezone.utc)


def new_id() -> str:
    return str(uuid.uuid4())


class Role(str, enum.Enum):
    CITIZEN = "CITIZEN"
    SHELTER_MANAGER = "SHELTER_MANAGER"
    ADMIN = "ADMIN"


class ResourceType(str, enum.Enum):
    BEDS = "beds"
    FOOD = "food"
    MEDICAL = "medical"


class Timestamps:
    created_at: Mapped[datetime] = mapped_column(default=now)
    updated_at: Mapped[datetime] = mapped_column(default=now, onupdate=now)


class User(Timestamps, Base):
    __tablename__ = "users"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    full_name: Mapped[str] = mapped_column(String(100))
    email: Mapped[str] = mapped_column(String(254), unique=True)
    phone_number: Mapped[str | None] = mapped_column(String(20))
    password_hash: Mapped[str] = mapped_column(String(255))
    role: Mapped[Role] = mapped_column(default=Role.CITIZEN)
    is_active: Mapped[bool] = mapped_column(default=True)


class Shelter(Timestamps, Base):
    __tablename__ = "shelters"
    __table_args__ = (
        CheckConstraint("latitude BETWEEN -90 AND 90"),
        CheckConstraint("longitude BETWEEN -180 AND 180"),
    )
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    name: Mapped[str] = mapped_column(String(150))
    description: Mapped[str] = mapped_column(String(1000), default="")
    address: Mapped[str] = mapped_column(String(300))
    latitude: Mapped[float]
    longitude: Mapped[float]
    contact_phone: Mapped[str | None] = mapped_column(String(20))
    is_open: Mapped[bool] = mapped_column(default=False)
    is_demo: Mapped[bool] = mapped_column(default=False)
    status_updated_by: Mapped[str | None] = mapped_column(ForeignKey("users.id"))
    status_updated_at: Mapped[datetime | None]
    resource_version: Mapped[int] = mapped_column(default=0)
    inventory: Mapped[list["ShelterResource"]] = relationship(
        cascade="all, delete-orphan", lazy="selectin"
    )


class ShelterResource(Base):
    __tablename__ = "shelter_resources"
    __table_args__ = (
        UniqueConstraint("shelter_id", "type"),
        CheckConstraint("available >= 0 AND available <= total"),
    )
    id: Mapped[int] = mapped_column(primary_key=True)
    shelter_id: Mapped[str] = mapped_column(ForeignKey("shelters.id"))
    type: Mapped[ResourceType]
    available: Mapped[int]
    total: Mapped[int]
    updated_by: Mapped[str] = mapped_column(ForeignKey("users.id"))
    updated_at: Mapped[datetime] = mapped_column(default=now, onupdate=now)


class ShelterManager(Base):
    __tablename__ = "shelter_managers"
    shelter_id: Mapped[str] = mapped_column(ForeignKey("shelters.id"), primary_key=True)
    user_id: Mapped[str] = mapped_column(ForeignKey("users.id"), primary_key=True)


class HazardCategory(str, enum.Enum):
    FLOOD = "FLOOD"
    ROAD_BLOCKAGE = "ROAD_BLOCKAGE"
    DAMAGED_BUILDING = "DAMAGED_BUILDING"
    FALLEN_TREE = "FALLEN_TREE"
    BRIDGE_DAMAGE = "BRIDGE_DAMAGE"
    ELECTRICAL_HAZARD = "ELECTRICAL_HAZARD"
    DEBRIS = "DEBRIS"
    LANDSLIDE = "LANDSLIDE"
    OTHER = "OTHER"


class HazardSeverity(str, enum.Enum):
    LOW = "LOW"
    MODERATE = "MODERATE"
    HIGH = "HIGH"
    CRITICAL = "CRITICAL"


class ReportStatus(str, enum.Enum):
    PENDING = "PENDING"
    VERIFIED = "VERIFIED"
    REJECTED = "REJECTED"
    EXPIRED = "EXPIRED"


# Allowed status changes. REJECTED and EXPIRED are final.
TRANSITIONS = {
    ReportStatus.PENDING: {ReportStatus.VERIFIED, ReportStatus.REJECTED, ReportStatus.EXPIRED},
    ReportStatus.VERIFIED: {ReportStatus.EXPIRED},
    ReportStatus.REJECTED: set(),
    ReportStatus.EXPIRED: set(),
}


class HazardReport(Timestamps, Base):
    __tablename__ = "hazard_reports"
    __table_args__ = (
        CheckConstraint("latitude BETWEEN -90 AND 90"),
        CheckConstraint("longitude BETWEEN -180 AND 180"),
        Index("ix_hazard_reports_status_location", "status", "latitude", "longitude"),
        Index("ix_hazard_reports_reporter", "reporter_id", "created_at"),
    )
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    reporter_id: Mapped[str] = mapped_column(ForeignKey("users.id"))
    category: Mapped[HazardCategory]
    severity: Mapped[HazardSeverity]
    description: Mapped[str] = mapped_column(String(1000))
    latitude: Mapped[float]
    longitude: Mapped[float]
    status: Mapped[ReportStatus] = mapped_column(default=ReportStatus.PENDING)
    # Verification metadata: only ever written by the server.
    reviewed_by: Mapped[str | None] = mapped_column(ForeignKey("users.id"))
    reviewed_at: Mapped[datetime | None]
    review_reason: Mapped[str | None] = mapped_column(String(500))
    expires_at: Mapped[datetime | None]


class HazardSubmission(Base):
    """Idempotency record for a report sent by a retrying client. A separate table, so
    existing databases gain it through create_all without altering hazard_reports."""

    __tablename__ = "hazard_submissions"
    reporter_id: Mapped[str] = mapped_column(ForeignKey("users.id"), primary_key=True)
    idempotency_key: Mapped[str] = mapped_column(String(64), primary_key=True)
    report_id: Mapped[str] = mapped_column(ForeignKey("hazard_reports.id"), unique=True)


class HazardEvent(Base):
    """Append-only history of status changes. actor_id is None for automatic expiry."""

    __tablename__ = "hazard_events"
    id: Mapped[int] = mapped_column(primary_key=True)
    report_id: Mapped[str] = mapped_column(ForeignKey("hazard_reports.id"), index=True)
    from_status: Mapped[ReportStatus | None]
    to_status: Mapped[ReportStatus]
    actor_id: Mapped[str | None] = mapped_column(ForeignKey("users.id"))
    reason: Mapped[str | None] = mapped_column(String(500))
    created_at: Mapped[datetime] = mapped_column(default=now)


class SosCategory(str, enum.Enum):
    MEDICAL = "MEDICAL"
    TRAPPED = "TRAPPED"
    FLOOD = "FLOOD"
    FIRE = "FIRE"
    SECURITY = "SECURITY"
    OTHER = "OTHER"


class SosStatus(str, enum.Enum):
    """Rescue state. Delivery state (pending/failed/received) lives only on the phone."""
    UNACKNOWLEDGED = "UNACKNOWLEDGED"
    ACKNOWLEDGED = "ACKNOWLEDGED"
    RESOLVED = "RESOLVED"
    CANCELLED = "CANCELLED"


SOS_TRANSITIONS = {
    SosStatus.UNACKNOWLEDGED: {SosStatus.ACKNOWLEDGED, SosStatus.CANCELLED},
    SosStatus.ACKNOWLEDGED: {SosStatus.RESOLVED, SosStatus.CANCELLED},
    SosStatus.RESOLVED: set(),
    SosStatus.CANCELLED: set(),
}


class SosAlert(Base):
    __tablename__ = "sos_alerts"
    __table_args__ = (
        UniqueConstraint("sender_id", "idempotency_key"),
        CheckConstraint("latitude IS NULL OR latitude BETWEEN -90 AND 90"),
        CheckConstraint("longitude IS NULL OR longitude BETWEEN -180 AND 180"),
        CheckConstraint("(latitude IS NULL) = (longitude IS NULL)"),
        Index("ix_sos_status_created", "status", "created_at"),
    )
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    sender_id: Mapped[str] = mapped_column(ForeignKey("users.id"))
    idempotency_key: Mapped[str] = mapped_column(String(64))
    sender_name: Mapped[str | None] = mapped_column(String(100))
    category: Mapped[SosCategory]
    headcount: Mapped[int]
    notes: Mapped[str | None] = mapped_column(String(1000))
    latitude: Mapped[float | None]
    longitude: Mapped[float | None]
    accuracy_m: Mapped[float | None]
    location_captured_at: Mapped[datetime | None]
    location_is_last_known: Mapped[bool] = mapped_column(default=False)
    client_created_at: Mapped[datetime | None]
    created_at: Mapped[datetime] = mapped_column(default=now)  # when the server received it
    status: Mapped[SosStatus] = mapped_column(default=SosStatus.UNACKNOWLEDGED)
    updated_at: Mapped[datetime] = mapped_column(default=now)


class SosEvent(Base):
    __tablename__ = "sos_events"
    id: Mapped[int] = mapped_column(primary_key=True)
    alert_id: Mapped[str] = mapped_column(ForeignKey("sos_alerts.id"), index=True)
    from_status: Mapped[SosStatus | None]
    to_status: Mapped[SosStatus]
    actor_id: Mapped[str] = mapped_column(ForeignKey("users.id"))
    note: Mapped[str | None] = mapped_column(String(500))
    created_at: Mapped[datetime] = mapped_column(default=now)


class CommunityLifecycleStatus(str, enum.Enum):
    SOS_RECEIVED = "SOS_RECEIVED"
    NEARBY_USERS_NOTIFIED = "NEARBY_USERS_NOTIFIED"
    ASSISTANCE_OFFERED = "ASSISTANCE_OFFERED"
    RESPONDER_EN_ROUTE = "RESPONDER_EN_ROUTE"
    RESPONDER_ARRIVED = "RESPONDER_ARRIVED"
    ASSISTANCE_CANCELLED = "ASSISTANCE_CANCELLED"
    EMERGENCY_RESOLVED = "EMERGENCY_RESOLVED"


class NotificationDeliveryStatus(str, enum.Enum):
    PENDING = "PENDING"
    SENT = "SENT"
    CONFIRMED_DELIVERED = "CONFIRMED_DELIVERED"
    FAILED = "FAILED"
    EXPIRED = "EXPIRED"


class ResponderAssignmentStatus(str, enum.Enum):
    ACCEPTED = "ACCEPTED"
    EN_ROUTE = "EN_ROUTE"
    ARRIVED = "ARRIVED"
    UNABLE_TO_ASSIST = "UNABLE_TO_ASSIST"
    CANCELLED = "CANCELLED"


class UserAvailability(Base):
    """Voluntary nearby emergency availability, recent position, and push registration token."""

    __tablename__ = "user_availability"
    __table_args__ = (
        CheckConstraint("latitude IS NULL OR latitude BETWEEN -90 AND 90"),
        CheckConstraint("longitude IS NULL OR longitude BETWEEN -180 AND 180"),
        CheckConstraint("(latitude IS NULL) = (longitude IS NULL)"),
        Index("ix_user_avail_eligible", "alerts_enabled", "location_updated_at"),
    )
    user_id: Mapped[str] = mapped_column(ForeignKey("users.id"), primary_key=True)
    alerts_enabled: Mapped[bool] = mapped_column(default=False)
    available_to_assist: Mapped[bool] = mapped_column(default=False)
    latitude: Mapped[float | None]
    longitude: Mapped[float | None]
    accuracy_m: Mapped[float | None]
    location_updated_at: Mapped[datetime | None]
    fcm_token: Mapped[str | None] = mapped_column(String(512))
    token_updated_at: Mapped[datetime | None]
    updated_at: Mapped[datetime] = mapped_column(default=now, onupdate=now)


class SosCommunityEvent(Base):
    """One community response record per stored SOS alert (unique sos_id prevents duplicates)."""

    __tablename__ = "sos_community_events"
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    sos_id: Mapped[str] = mapped_column(ForeignKey("sos_alerts.id"), unique=True, index=True)
    lifecycle_status: Mapped[CommunityLifecycleStatus] = mapped_column(
        default=CommunityLifecycleStatus.SOS_RECEIVED
    )
    eligible_count: Mapped[int] = mapped_column(default=0)
    notification_attempts: Mapped[int] = mapped_column(default=0)
    accepted_count: Mapped[int] = mapped_column(default=0)
    expires_at: Mapped[datetime]
    created_at: Mapped[datetime] = mapped_column(default=now)
    updated_at: Mapped[datetime] = mapped_column(default=now, onupdate=now)


class EmergencyNotification(Base):
    """Persistent push notification attempt/delivery log per nearby recipient."""

    __tablename__ = "emergency_notifications"
    __table_args__ = (
        UniqueConstraint("event_id", "recipient_user_id"),
        Index("ix_emergency_notif_recipient_status", "recipient_user_id", "status"),
    )
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    event_id: Mapped[str] = mapped_column(ForeignKey("sos_community_events.id"), index=True)
    sos_id: Mapped[str] = mapped_column(ForeignKey("sos_alerts.id"), index=True)
    recipient_user_id: Mapped[str] = mapped_column(ForeignKey("users.id"), index=True)
    distance_km: Mapped[float]
    status: Mapped[NotificationDeliveryStatus] = mapped_column(
        default=NotificationDeliveryStatus.PENDING
    )
    attempts: Mapped[int] = mapped_column(default=0)
    provider_message_id: Mapped[str | None] = mapped_column(String(256))
    last_error: Mapped[str | None] = mapped_column(String(500))
    confirmed_at: Mapped[datetime | None]
    created_at: Mapped[datetime] = mapped_column(default=now)
    updated_at: Mapped[datetime] = mapped_column(default=now, onupdate=now)


class EmergencyResponder(Base):
    """Community volunteer responder assignment (distinct from verified professionals)."""

    __tablename__ = "emergency_responders"
    __table_args__ = (UniqueConstraint("event_id", "responder_user_id"),)
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    event_id: Mapped[str] = mapped_column(ForeignKey("sos_community_events.id"), index=True)
    sos_id: Mapped[str] = mapped_column(ForeignKey("sos_alerts.id"), index=True)
    responder_user_id: Mapped[str] = mapped_column(ForeignKey("users.id"), index=True)
    responder_name: Mapped[str] = mapped_column(String(100))
    status: Mapped[ResponderAssignmentStatus] = mapped_column(
        default=ResponderAssignmentStatus.ACCEPTED
    )
    distance_km: Mapped[float | None]
    accepted_at: Mapped[datetime] = mapped_column(default=now)
    updated_at: Mapped[datetime] = mapped_column(default=now, onupdate=now)


class CommunityStatusHistory(Base):
    """Append-only lifecycle audit trail for a community emergency event."""

    __tablename__ = "community_status_history"
    id: Mapped[int] = mapped_column(primary_key=True)
    event_id: Mapped[str] = mapped_column(ForeignKey("sos_community_events.id"), index=True)
    from_status: Mapped[CommunityLifecycleStatus | None]
    to_status: Mapped[CommunityLifecycleStatus]
    actor_id: Mapped[str] = mapped_column(ForeignKey("users.id"))
    note: Mapped[str | None] = mapped_column(String(500))
    created_at: Mapped[datetime] = mapped_column(default=now)


class SafeZone(Timestamps, Base):
    """Administrator-verified safe zones displayed explicitly on the disaster map."""

    __tablename__ = "safe_zones"
    __table_args__ = (
        CheckConstraint("latitude BETWEEN -90 AND 90"),
        CheckConstraint("longitude BETWEEN -180 AND 180"),
        CheckConstraint("radius_m BETWEEN 20 AND 5000"),
    )
    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=new_id)
    name: Mapped[str] = mapped_column(String(150))
    description: Mapped[str] = mapped_column(String(1000), default="")
    latitude: Mapped[float]
    longitude: Mapped[float]
    radius_m: Mapped[float] = mapped_column(default=150.0)
    accessibility: Mapped[str] = mapped_column(String(300), default="Accessible")
    is_verified: Mapped[bool] = mapped_column(default=True)
    is_active: Mapped[bool] = mapped_column(default=True)
    is_demo: Mapped[bool] = mapped_column(default=False)
    verified_by: Mapped[str | None] = mapped_column(ForeignKey("users.id"))
    verified_at: Mapped[datetime] = mapped_column(default=now)
