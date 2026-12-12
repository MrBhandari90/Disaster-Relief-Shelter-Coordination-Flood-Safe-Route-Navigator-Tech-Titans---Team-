from fastapi import APIRouter, Depends, HTTPException, Query
from sqlalchemy import func, select, update
from sqlalchemy.orm import Session

from app.api.deps import managed_shelter, require_roles
from app.db.session import get_db
from app.models import ResourceType, Role, Shelter, ShelterResource, User, now
from app.schemas import (ResourcesPatch, ShelterCreate, ShelterOut, ShelterPage,
                         ShelterPatch, StatusPatch)

router = APIRouter(prefix="/shelters", tags=["shelters"])
MANAGER_FIELDS = {"description", "contact_phone"}


@router.get("", response_model=ShelterPage)
def list_shelters(
    page: int = Query(1, ge=1, le=10_000),
    page_size: int = Query(20, ge=1, le=100),
    is_open: bool | None = None,
    db: Session = Depends(get_db),
):
    where = [] if is_open is None else [Shelter.is_open == is_open]
    total = db.scalar(select(func.count()).select_from(Shelter).where(*where))
    query = (select(Shelter).where(*where).order_by(Shelter.name, Shelter.id)
             .offset((page - 1) * page_size).limit(page_size))
    items = [ShelterOut.of(s) for s in db.scalars(query)]
    return ShelterPage(items=items, total=total, page=page, page_size=page_size)


@router.get("/{shelter_id}", response_model=ShelterOut)
def get_shelter(shelter_id: str, db: Session = Depends(get_db)):
    shelter = db.get(Shelter, shelter_id)
    if shelter is None:
        raise HTTPException(404, "Shelter not found")
    return ShelterOut.of(shelter)


@router.post("", status_code=201, response_model=ShelterOut)
def create_shelter(data: ShelterCreate, db: Session = Depends(get_db),
                   _: User = Depends(require_roles(Role.ADMIN))):
    shelter = Shelter(**data.model_dump())
    db.add(shelter)
    db.commit()
    return ShelterOut.of(shelter)


@router.patch("/{shelter_id}", response_model=ShelterOut)
def edit_shelter(data: ShelterPatch, target=Depends(managed_shelter),
                 db: Session = Depends(get_db)):
    shelter, user = target
    changes = data.model_dump(exclude_unset=True)
    if user.role != Role.ADMIN and set(changes) - MANAGER_FIELDS:
        raise HTTPException(403, "Managers may change only description and contact_phone")
    for name, value in changes.items():
        setattr(shelter, name, value)
    db.commit()
    return ShelterOut.of(shelter)


@router.patch("/{shelter_id}/status", response_model=ShelterOut)
def set_status(data: StatusPatch, target=Depends(managed_shelter),
               db: Session = Depends(get_db)):
    shelter, user = target
    shelter.is_open = data.is_open
    shelter.status_updated_by, shelter.status_updated_at = user.id, now()
    db.commit()
    return ShelterOut.of(shelter)


@router.patch("/{shelter_id}/resources", response_model=ShelterOut)
def set_resources(data: ResourcesPatch, target=Depends(managed_shelter),
                  db: Session = Depends(get_db)):
    shelter, user = target
    # Compare-and-swap on the version so concurrent edits cannot overwrite each other.
    claimed = db.execute(
        update(Shelter)
        .where(Shelter.id == shelter.id, Shelter.resource_version == data.expected_version)
        .values(resource_version=data.expected_version + 1)
    )
    if claimed.rowcount != 1:
        raise HTTPException(409, "Resources changed since you loaded them. Reload and retry.")
    stored = {r.type: r for r in shelter.inventory}
    for kind in ResourceType:
        amount = getattr(data, kind.value)
        if amount is None:
            continue
        record = stored.get(kind)
        if record is None:
            record = ShelterResource(type=kind)
            shelter.inventory.append(record)
        record.available, record.total = amount.available, amount.total
        record.updated_by, record.updated_at = user.id, now()
    db.commit()
    db.refresh(shelter)
    return ShelterOut.of(shelter)
