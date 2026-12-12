"""Hazard-data contract. Part 6 will implement a provider backed by verified reports."""
import enum
import logging
from dataclasses import dataclass, field
from datetime import datetime, timezone
from typing import Protocol

logger = logging.getLogger(__name__)


class HazardStatus(str, enum.Enum):
    UNVERIFIED = "unverified"
    CONFIRMED = "confirmed"


class Severity(str, enum.Enum):
    LOW = "low"
    MODERATE = "moderate"
    HIGH = "high"
    BLOCKED = "blocked"


@dataclass(frozen=True)
class Hazard:
    id: str
    status: HazardStatus
    severity: Severity
    segment_ids: frozenset[str]  # see graph.segment_id and RoadGraph.segments_near
    active: bool = True
    expires_at: datetime | None = None  # a naive value is read as UTC

    def applies(self, now: datetime) -> bool:
        expires = self.expires_at
        if expires is not None and expires.tzinfo is None:
            expires = expires.replace(tzinfo=timezone.utc)
        return (self.status == HazardStatus.CONFIRMED and self.active
                and (expires is None or expires > now))


@dataclass(frozen=True)
class HazardSnapshot:
    hazards: tuple[Hazard, ...] = ()
    connected: bool = False  # False: there is no hazard data source at all
    updated_at: datetime | None = None
    unmatched: int = 0  # verified reports not applied: no single clear road segment
    revision: str = ""  # changes whenever the set of applicable hazards changes


class HazardProvider(Protocol):
    def snapshot(self) -> HazardSnapshot:
        """Current hazard data. Raise if the source cannot be read."""


class EmptyHazardProvider:
    """Normal operation until Part 6: no hazard source is connected."""

    def snapshot(self) -> HazardSnapshot:
        return HazardSnapshot()


@dataclass(frozen=True)
class Restrictions:
    blocked: frozenset[str] = frozenset()
    factors: dict[str, float] = field(default_factory=dict)
    applied_hazards: int = 0


def build_restrictions(snapshot: HazardSnapshot, known_segments: set[str], now: datetime,
                       low_factor: float, moderate_factor: float) -> Restrictions:
    """Safety policy: confirmed BLOCKED and HIGH are never traversed. Confirmed
    MODERATE and LOW multiply the segment cost. The largest factor wins."""
    blocked, factors, applied = set(), {}, 0
    for hazard in snapshot.hazards:
        if not hazard.applies(now):
            continue
        matched = hazard.segment_ids & known_segments
        if len(matched) != len(hazard.segment_ids) or not matched:
            logger.warning("Confirmed hazard %s has segments missing from this graph", hazard.id)
        if not matched:
            continue
        applied += 1
        if hazard.severity in (Severity.BLOCKED, Severity.HIGH):
            blocked |= matched
            continue
        factor = low_factor if hazard.severity == Severity.LOW else moderate_factor
        for segment in matched:
            factors[segment] = max(factor, factors.get(segment, 1.0))
    return Restrictions(frozenset(blocked), factors, applied)
