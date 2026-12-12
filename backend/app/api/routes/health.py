import logging

from fastapi import APIRouter, Depends, Request, Response, status
from sqlalchemy import text
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from app.db.session import get_db

router = APIRouter(tags=["health"])
logger = logging.getLogger(__name__)


@router.get("/health")
def health(request: Request, response: Response, db: Session = Depends(get_db)) -> dict[str, str]:
    settings = request.app.state.settings
    try:
        db.execute(text("SELECT 1"))
        state, database = "ok", "connected"
    except SQLAlchemyError:
        logger.exception("Database health check failed")
        state, database = "degraded", "disconnected"
        response.status_code = status.HTTP_503_SERVICE_UNAVAILABLE
    return {
        "status": state,
        "application": settings.app_name,
        "version": settings.api_version,
        "database": database,
    }
