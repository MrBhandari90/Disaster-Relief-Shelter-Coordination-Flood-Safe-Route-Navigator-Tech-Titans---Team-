"""Hazard provider backed by verified reports in SQLite.

Only VERIFIED, non-expired reports are read. Each is matched to one road segment:
the nearest segment within hazard_match_radius_m, provided no different segment is
within hazard_ambiguity_margin_m of that distance (a report at a junction is ambiguous).
Ambiguous or unmatched reports are not applied; they are counted in the snapshot.
"""
import hashlib
import logging
import threading
from datetime import datetime, timezone

from sqlalchemy import select
from sqlalchemy.orm import Session, sessionmaker

from app.core.config import Settings
from app.models import HazardReport, HazardSeverity, ReportStatus, now
from app.routing.graph import GraphManager
from app.routing.hazards import Hazard, HazardSnapshot, HazardStatus, Severity

logger = logging.getLogger(__name__)

SEVERITY_MAP = {
    HazardSeverity.LOW: Severity.LOW,
    HazardSeverity.MODERATE: Severity.MODERATE,
    HazardSeverity.HIGH: Severity.HIGH,
    HazardSeverity.CRITICAL: Severity.BLOCKED,
}


def active_verified(db: Session, at: datetime | None = None) -> list[HazardReport]:
    at = at or now()
    rows = db.scalars(select(HazardReport).where(
        HazardReport.status == ReportStatus.VERIFIED).order_by(HazardReport.id)).all()
    return [r for r in rows if r.expires_at is None or _utc(r.expires_at) > at]


def _utc(value: datetime) -> datetime:
    return value if value.tzinfo else value.replace(tzinfo=timezone.utc)


def revision_of(reports) -> str:
    """Short fingerprint of the active verified set; changes on verify, expiry or edit."""
    digest = hashlib.sha1()
    for r in sorted(reports, key=lambda r: r.id):
        digest.update(f"{r.id}|{r.updated_at.isoformat()}|{r.severity.value};".encode())
    return digest.hexdigest()[:12]


def current_revision(db: Session) -> str:
    return revision_of(active_verified(db))


class DatabaseHazardProvider:
    def __init__(self, session_factory: sessionmaker[Session], graphs: GraphManager,
                 settings: Settings):
        self.session_factory, self.graphs, self.settings = session_factory, graphs, settings
        self._cache: dict[tuple, frozenset[str] | None] = {}
        self._lock = threading.Lock()

    def _match(self, road, report: HazardReport) -> frozenset[str] | None:
        key = (id(road), report.id, report.latitude, report.longitude)
        with self._lock:
            if key in self._cache:
                return self._cache[key]
        near = road.segment_distances(
            report.latitude, report.longitude, self.settings.hazard_match_radius_m)
        result = None
        if near:
            ordered = sorted(near.items(), key=lambda item: (item[1], item[0]))
            nearest_id, nearest = ordered[0]
            rivals = [s for s, d in ordered[1:]
                      if d - nearest <= self.settings.hazard_ambiguity_margin_m]
            if rivals:
                logger.warning("Verified hazard %s is ambiguous between road segments; "
                               "not applied to routing", report.id)
            else:
                result = frozenset({nearest_id})
        else:
            logger.warning("Verified hazard %s is not near any loaded road segment", report.id)
        with self._lock:
            self._cache[key] = result
        return result

    def snapshot(self) -> HazardSnapshot:
        road = self.graphs.get()
        with self.session_factory() as db:
            reports = active_verified(db)
        hazards, unmatched = [], 0
        for report in reports:
            segments = self._match(road, report)
            if segments is None:
                unmatched += 1
                continue
            hazards.append(Hazard(
                id=report.id, status=HazardStatus.CONFIRMED,
                severity=SEVERITY_MAP[report.severity], segment_ids=segments,
                expires_at=report.expires_at))
        return HazardSnapshot(tuple(hazards), connected=True, updated_at=now(),
                              unmatched=unmatched, revision=revision_of(reports))
