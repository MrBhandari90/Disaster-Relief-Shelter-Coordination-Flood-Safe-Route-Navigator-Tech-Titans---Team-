from fastapi import Depends, HTTPException, Request
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.orm import Session

from app.core.security import read_token
from app.db.session import get_db
from app.models import Role, Shelter, ShelterManager, User

bearer = HTTPBearer(auto_error=False)


def current_user(
    request: Request,
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer),
    db: Session = Depends(get_db),
) -> User:
    secret = request.app.state.settings.jwt_secret.get_secret_value()
    user_id = read_token(credentials.credentials, secret) if credentials else None
    user = db.get(User, user_id) if user_id else None
    if user is None:
        raise HTTPException(401, "Not authenticated", {"WWW-Authenticate": "Bearer"})
    return user


def active_user(user: User = Depends(current_user)) -> User:
    if not user.is_active:
        raise HTTPException(403, "Account is inactive")
    return user


def require_roles(*roles: Role):
    def check(user: User = Depends(active_user)) -> User:
        if user.role not in roles:
            raise HTTPException(403, "Not permitted")
        return user

    return check


def managed_shelter(
    shelter_id: str,
    user: User = Depends(require_roles(Role.ADMIN, Role.SHELTER_MANAGER)),
    db: Session = Depends(get_db),
) -> tuple[Shelter, User]:
    if user.role != Role.ADMIN and db.get(ShelterManager, (shelter_id, user.id)) is None:
        raise HTTPException(403, "Not permitted")
    shelter = db.get(Shelter, shelter_id)
    if shelter is None:
        raise HTTPException(404, "Shelter not found")
    return shelter, user
