from datetime import datetime, timedelta, timezone

import jwt
from argon2 import PasswordHasher
from argon2.exceptions import Argon2Error, InvalidHashError

hasher = PasswordHasher()  # Argon2id with the library's default parameters
DUMMY_HASH = hasher.hash("placeholder-for-unknown-accounts")


def verify_password(password_hash: str, password: str) -> bool:
    try:
        return hasher.verify(password_hash, password)
    except (Argon2Error, InvalidHashError):
        return False


def create_token(user_id: str, secret: str, minutes: int) -> str:
    issued = datetime.now(timezone.utc)
    claims = {"sub": user_id, "type": "access", "iat": issued,
              "exp": issued + timedelta(minutes=minutes)}
    return jwt.encode(claims, secret, algorithm="HS256")


def read_token(token: str, secret: str) -> str | None:
    try:
        claims = jwt.decode(token, secret, algorithms=["HS256"],
                            options={"require": ["sub", "exp", "iat", "type"]})
    except jwt.InvalidTokenError:
        return None
    return claims["sub"] if claims["type"] == "access" else None
