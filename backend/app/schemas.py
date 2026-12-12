from datetime import datetime, timezone
from typing import Annotated

from pydantic import (AfterValidator, BaseModel, ConfigDict, EmailStr, Field,
                      StringConstraints, model_validator)

from app.models import (HazardCategory, HazardEvent, HazardReport, HazardSeverity,
                        ReportStatus, ResourceType, Role, Shelter)

Email = Annotated[EmailStr, AfterValidator(str.lower)]
Phone = Annotated[str, StringConstraints(strip_whitespace=True, pattern=r"^\+?[0-9 ()-]{3,20}$")]


def text(max_length: int, min_length: int = 1):
    return Annotated[str, StringConstraints(
        strip_whitespace=True, min_length=min_length, max_length=max_length)]


class Input(BaseModel):
    model_config = ConfigDict(extra="forbid")


class Register(Input):
    full_name: text(100)
    email: Email
    password: str = Field(min_length=8, max_length=128)
    phone_number: Phone | None = None


class Login(Input):
    email: Email
    password: str = Field(min_length=1, max_length=128)


class UserOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    id: str
    full_name: str
    email: str
    phone_number: str | None
    role: Role


class TokenOut(BaseModel):
    access_token: str
    token_type: str = "bearer"
    expires_in: int
    user: UserOut


class ShelterCreate(Input):
    name: text(150)
    description: text(1000, 0) = ""
    address: text(300)
    latitude: float = Field(ge=-90, le=90)
    longitude: float = Field(ge=-180, le=180)
    contact_phone: Phone | None = None


class ShelterPatch(Input):
    name: text(150) | None = None
    description: text(1000, 0) | None = None
    address: text(300) | None = None
    latitude: float | None = Field(None, ge=-90, le=90)
    longitude: float | None = Field(None, ge=-180, le=180)
    contact_phone: Phone | None = None

    @model_validator(mode="after")
    def reject_nulls(self):
        for name in self.model_fields_set - {"contact_phone"}:
            if getattr(self, name) is None:
                raise ValueError(f"{name} cannot be null")
        return self


class StatusPatch(Input):
    is_open: bool


class Amount(Input):
    available: int = Field(ge=0, le=1_000_000, strict=True)
    total: int = Field(ge=0, le=1_000_000, strict=True)

    @model_validator(mode="after")
    def within_total(self):
        if self.available > self.total:
            raise ValueError("available cannot exceed total")
        return self


class ResourcesPatch(Input):
    expected_version: int = Field(ge=0)
    beds: Amount | None = None
    food: Amount | None = None
    medical: Amount | None = None

    @model_validator(mode="after")
    def at_least_one(self):
        if not (self.beds or self.food or self.medical):
            raise ValueError("provide at least one resource")
        return self


class AmountOut(BaseModel):
    available: int
    total: int


class ShelterOut(BaseModel):
    id: str
    name: str
    description: str
    address: str
    latitude: float
    longitude: float
    contact_phone: str | None
    is_open: bool
    is_demo: bool
    resources: dict[str, AmountOut | None]
    resource_version: int
    created_at: datetime
    updated_at: datetime
    status_updated_at: datetime | None

    @classmethod
    def of(cls, shelter: Shelter) -> "ShelterOut":
        stored = {r.type: AmountOut(available=r.available, total=r.total) for r in shelter.inventory}
        fields = {n: getattr(shelter, n) for n in cls.model_fields if n != "resources"}
        return cls(**fields, resources={t.value: stored.get(t) for t in ResourceType})


class RouteRequest(Input):
    latitude: float = Field(ge=-90, le=90, allow_inf_nan=False)
    longitude: float = Field(ge=-180, le=180, allow_inf_nan=False)
    #: Device time of the observation, for reports queued offline. Informational only.
    observed_at: datetime | None = None
    headcount: int | None = Field(None, ge=1, le=1000, strict=True)


class LineString(BaseModel):
    type: str = "LineString"
    coordinates: list[tuple[float, float]]  # [longitude, latitude]


class RouteSafety(BaseModel):
    summary: str
    warning: str
    hazard_data: str  # "connected" or "not_connected"
    hazard_data_updated_at: datetime | None
    hazard_penalties_applied: bool
    hazard_revision: str = ""
    unmatched_hazards: int = 0
    penalised_segments_on_route: int


class GraphInfo(BaseModel):
    source: str | None
    source_date: str | None
    attribution: str


class RouteOut(BaseModel):
    shelter_id: str
    shelter_name: str
    shelter_address: str
    is_open: bool
    is_demo: bool
    available_beds: int | None
    latitude: float
    longitude: float
    distance_m: float
    estimated_duration_s: int | None
    duration_basis: str | None
    travel_mode: str | None
    geometry: LineString
    origin_snap_m: float
    destination_snap_m: float
    calculated_at: datetime
    safety: RouteSafety
    graph: GraphInfo
    segment_ids: list[str] = Field(default_factory=list)


class ShelterPage(BaseModel):
    items: list[ShelterOut]
    total: int
    page: int
    page_size: int


def _as_utc(value):
    return value if value is None or value.tzinfo else value.replace(tzinfo=timezone.utc)


UtcDatetime = Annotated[datetime, AfterValidator(_as_utc)]


class HazardCreate(Input):
    """Everything else (reporter, status, verification fields) is set by the server;
    extra fields are rejected."""
    category: HazardCategory
    severity: HazardSeverity
    description: text(1000, min_length=3)
    latitude: float = Field(ge=-90, le=90, allow_inf_nan=False)
    longitude: float = Field(ge=-180, le=180, allow_inf_nan=False)
    #: Device time of the observation, for reports queued offline. Informational only.
    observed_at: datetime | None = None


class ReasonBody(Input):
    reason: text(500, min_length=3)


class OptionalReasonBody(Input):
    reason: text(500, min_length=3) | None = None


class VerifyBody(Input):
    valid_for_hours: int | None = Field(None, ge=1, le=720, strict=True)
    note: text(500) | None = None


class HazardOut(BaseModel):
    """Public view. Never contains who reported it."""
    model_config = ConfigDict(from_attributes=True)
    id: str
    category: HazardCategory
    severity: HazardSeverity
    description: str
    latitude: float
    longitude: float
    status: ReportStatus
    created_at: UtcDatetime
    expires_at: UtcDatetime | None


class MyHazardOut(HazardOut):
    reviewed_at: UtcDatetime | None
    review_reason: str | None


class AdminHazardOut(MyHazardOut):
    reporter_id: str
    reviewed_by: str | None


class HazardList(BaseModel):
    items: list[HazardOut]
    total: int
    truncated: bool
    revision: str  # fingerprint of ALL active verified hazards; changes when routing inputs change


class MyHazardList(BaseModel):
    items: list[MyHazardOut]
    total: int


class HazardEventOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    from_status: ReportStatus | None
    to_status: ReportStatus
    actor_id: str | None
    reason: str | None
    created_at: UtcDatetime


# ---- SOS (Part 7) ----

from app.models import SosCategory, SosStatus  # noqa: E402


class SosCreate(Input):
    category: SosCategory = SosCategory.OTHER
    headcount: int = Field(1, ge=1, le=1000, strict=True)
    notes: text(1000) | None = None
    latitude: float | None = Field(None, ge=-90, le=90, allow_inf_nan=False)
    longitude: float | None = Field(None, ge=-180, le=180, allow_inf_nan=False)
    accuracy_m: float | None = Field(None, ge=0, le=100_000, allow_inf_nan=False)
    location_captured_at: datetime | None = None  # must carry a time zone
    location_is_last_known: bool = False
    client_created_at: datetime | None = None

    @model_validator(mode="after")
    def check_location(self):
        has = (self.latitude is not None, self.longitude is not None)
        if has[0] != has[1]:
            raise ValueError("latitude and longitude must be given together")
        if not has[0]:
            if self.accuracy_m is not None or self.location_captured_at is not None or self.location_is_last_known:
                raise ValueError("accuracy and capture time need a location")
        else:
            if self.location_captured_at is None:
                raise ValueError("a location needs the time it was captured")
        if self.location_captured_at is not None and self.location_captured_at.tzinfo is None:
            raise ValueError("location_captured_at needs a time zone")
        if self.client_created_at is not None and self.client_created_at.tzinfo is None:
            raise ValueError("client_created_at needs a time zone")
        return self


class SosMineOut(BaseModel):
    """What the sender sees. No responder identity."""
    model_config = ConfigDict(from_attributes=True)
    id: str
    category: SosCategory
    headcount: int
    notes: str | None
    latitude: float | None
    longitude: float | None
    accuracy_m: float | None
    location_captured_at: UtcDatetime | None
    location_is_last_known: bool = False
    client_created_at: UtcDatetime | None = None
    created_at: UtcDatetime
    status: SosStatus
    updated_at: UtcDatetime


class SosResponderOut(SosMineOut):
    sender_id: str
    sender_name: str | None = None
    location_age_s: int | None  # server receipt time minus capture time
    location_stale: bool


class SosEventOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    from_status: SosStatus | None
    to_status: SosStatus
    actor_id: str
    note: str | None
    created_at: UtcDatetime


class SosNote(Input):
    note: text(500) | None = None


class SosPage(BaseModel):
    items: list[SosResponderOut]
    total: int


# ---- Community Nearby Emergency Response ----

from app.models import (  # noqa: E402
    CommunityLifecycleStatus,
    NotificationDeliveryStatus,
    ResponderAssignmentStatus,
)


class AvailabilityUpdate(Input):
    alerts_enabled: bool
    available_to_assist: bool
    latitude: float | None = Field(None, ge=-90, le=90, allow_inf_nan=False)
    longitude: float | None = Field(None, ge=-180, le=180, allow_inf_nan=False)
    accuracy_m: float | None = Field(None, ge=0, le=100_000, allow_inf_nan=False)
    location_captured_at: datetime | None = None

    @model_validator(mode="after")
    def validate_location(self):
        has = (self.latitude is not None, self.longitude is not None)
        if has[0] != has[1]:
            raise ValueError("latitude and longitude must be given together")
        if has[0] and self.location_captured_at is not None and self.location_captured_at.tzinfo is None:
            raise ValueError("location_captured_at needs a time zone")
        return self


class TokenRegistrationIn(Input):
    fcm_token: str | None = Field(None, max_length=512)


class AvailabilityOut(BaseModel):
    alerts_enabled: bool
    available_to_assist: bool
    has_location: bool
    has_fcm_token: bool
    location_updated_at: UtcDatetime | None
    accuracy_m: float | None


class NotificationConfirmIn(Input):
    notification_id: str | None = None
    sos_id: str | None = None


class VerifiedHazardBrief(BaseModel):
    id: str
    category: HazardCategory
    severity: HazardSeverity
    description: str
    latitude: float
    longitude: float
    distance_km: float


class NearbyEmergencySummary(BaseModel):
    sos_id: str
    event_id: str
    category: SosCategory
    headcount: int
    distance_km: float
    lifecycle_status: CommunityLifecycleStatus
    my_responder_status: ResponderAssignmentStatus | None
    responders_count: int
    created_at: UtcDatetime
    expires_at: UtcDatetime


class NearbyEmergencyDetail(BaseModel):
    sos_id: str
    event_id: str
    category: SosCategory
    headcount: int
    notes: str | None
    distance_km: float
    location_freshness_s: int | None
    location_stale: bool
    location_is_last_known: bool
    approx_latitude: float | None
    approx_longitude: float | None
    # Exact coordinates are revealed ONLY after accepting assistance for active emergencies.
    latitude: float | None
    longitude: float | None
    responders_count: int
    max_responders: int
    lifecycle_status: CommunityLifecycleStatus
    my_responder_status: ResponderAssignmentStatus | None
    accepted_at: UtcDatetime | None
    created_at: UtcDatetime
    expires_at: UtcDatetime
    safety_warning: str
    nearby_verified_hazards: list[VerifiedHazardBrief]


class ResponderStatusUpdate(Input):
    status: ResponderAssignmentStatus


class CreatorResponderBrief(BaseModel):
    responder_name: str
    status: ResponderAssignmentStatus
    accepted_at: UtcDatetime
    updated_at: UtcDatetime
    verification_note: str


class CommunityStatusEventOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    from_status: CommunityLifecycleStatus | None
    to_status: CommunityLifecycleStatus
    note: str | None
    created_at: UtcDatetime


class SosCreatorProgressOut(BaseModel):
    sos_id: str
    event_id: str
    lifecycle_status: CommunityLifecycleStatus
    eligible_count: int
    notification_attempts: int
    sent_count: int
    confirmed_delivery_count: int
    failed_count: int
    accepted_responders_count: int
    responders: list[CreatorResponderBrief]
    status_history: list[CommunityStatusEventOut]
    expires_at: UtcDatetime


class AdminCommunityEventOut(BaseModel):
    event_id: str
    sos_id: str
    sender_name: str | None
    category: SosCategory
    sos_status: SosStatus
    lifecycle_status: CommunityLifecycleStatus
    latitude: float | None
    longitude: float | None
    eligible_count: int
    notification_attempts: int
    sent_count: int
    confirmed_delivery_count: int
    accepted_responders_count: int
    created_at: UtcDatetime
    updated_at: UtcDatetime
    expires_at: UtcDatetime


class AdminCommunityOverviewOut(BaseModel):
    active_events: list[AdminCommunityEventOut]
    resolved_events: list[AdminCommunityEventOut]
    push_configured: bool


# ---- Interactive Disaster Map Layers (Safe Zones & Blocked Roads) ----


class SafeZoneCreate(Input):
    name: text(150, min_length=2)
    description: text(1000) = ""
    latitude: float = Field(ge=-90, le=90, allow_inf_nan=False)
    longitude: float = Field(ge=-180, le=180, allow_inf_nan=False)
    radius_m: float = Field(150.0, ge=20, le=5000, allow_inf_nan=False)
    accessibility: text(300) = "Open and reachable"
    is_demo: bool = False


class SafeZoneUpdate(Input):
    name: text(150, min_length=2) | None = None
    description: text(1000) | None = None
    latitude: float | None = Field(None, ge=-90, le=90, allow_inf_nan=False)
    longitude: float | None = Field(None, ge=-180, le=180, allow_inf_nan=False)
    radius_m: float | None = Field(None, ge=20, le=5000, allow_inf_nan=False)
    accessibility: text(300) | None = None
    is_active: bool | None = None


class SafeZoneOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    id: str
    name: str
    description: str
    latitude: float
    longitude: float
    radius_m: float
    accessibility: str
    is_verified: bool
    is_active: bool
    is_demo: bool
    verified_at: UtcDatetime
    updated_at: UtcDatetime


class SafeZoneList(BaseModel):
    items: list[SafeZoneOut]
    total: int


class BlockedRoadOut(BaseModel):
    hazard_id: str
    segment_id: str
    category: HazardCategory
    severity: HazardSeverity
    reason: str
    verification_status: ReportStatus
    is_blocked: bool
    coordinates: list[list[float]]  # GeoJSON order [lon, lat]
    updated_at: UtcDatetime


class BlockedRoadList(BaseModel):
    items: list[BlockedRoadOut]
    total: int
    graph_available: bool
