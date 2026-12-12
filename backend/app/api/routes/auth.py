from fastapi import APIRouter, Depends, HTTPException, Request
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.api.deps import active_user
from app.core.security import DUMMY_HASH, create_token, hasher, verify_password
from app.db.session import get_db
from app.models import User
from app.schemas import Login, Register, TokenOut, UserOut

router = APIRouter(prefix="/auth", tags=["auth"])


@router.post("/register", status_code=201, response_model=UserOut)
def register(data: Register, db: Session = Depends(get_db)):
    user = User(full_name=data.full_name, email=data.email, phone_number=data.phone_number,
                password_hash=hasher.hash(data.password))
    db.add(user)
    try:
        db.commit()
    except IntegrityError:
        raise HTTPException(409, "An account with this email already exists")
    return user


@router.post("/login", response_model=TokenOut)
def login(data: Login, request: Request, db: Session = Depends(get_db)):
    user = db.scalar(select(User).where(User.email == data.email))
    valid = verify_password(user.password_hash if user else DUMMY_HASH, data.password)
    if not (user and valid and user.is_active):
        raise HTTPException(401, "Invalid email or password")
    settings = request.app.state.settings
    token = create_token(user.id, settings.jwt_secret.get_secret_value(),
                         settings.access_token_minutes)
    return TokenOut(access_token=token, expires_in=settings.access_token_minutes * 60,
                    user=UserOut.model_validate(user))


@router.get("/me", response_model=UserOut)
def me(user: User = Depends(active_user)):
    return user


@router.post("/logout")
def logout(_: User = Depends(active_user)) -> dict[str, str]:
    return {"detail": "Delete the token on the client. It is not revoked and stays valid until expiry."}
