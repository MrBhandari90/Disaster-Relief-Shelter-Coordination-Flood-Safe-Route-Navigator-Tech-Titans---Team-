from fastapi import APIRouter, Depends, Request
from sqlalchemy.orm import Session

from app.db.session import get_db
from app.routing.errors import RouteError
from app.routing.service import RouteService
from app.schemas import RouteOut, RouteRequest

router = APIRouter(prefix="/routes", tags=["routes"])


def route_service(request: Request) -> RouteService:
    return request.app.state.route_service


@router.get("/status")
def status(service: RouteService = Depends(route_service)) -> dict[str, str]:
    try:
        service.graphs.get()
    except RouteError as error:
        return {"status": "unavailable", "detail": error.message}
    return {"status": "available"}


@router.post("/nearest-shelter", response_model=RouteOut)
def nearest_shelter(data: RouteRequest, db: Session = Depends(get_db),
                    service: RouteService = Depends(route_service)):
    return service.nearest_shelter(db, data.latitude, data.longitude, data.headcount)


@router.post("/to-shelter/{shelter_id}", response_model=RouteOut)
def to_shelter(shelter_id: str, data: RouteRequest, db: Session = Depends(get_db),
               service: RouteService = Depends(route_service)):
    return service.to_shelter(db, shelter_id, data.latitude, data.longitude, data.headcount)
