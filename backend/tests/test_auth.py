from datetime import datetime, timedelta, timezone

import jwt
import pytest

from app.models import User
from tests.conftest import PASSWORD

REG = {"full_name": "Asha Test", "email": "  Asha@Example.com ", "password": PASSWORD}
ME = "/api/v1/auth/me"


def test_registration_creates_citizen_with_hashed_password(client):
    response = client.post("/api/v1/auth/register", json=REG)
    assert response.status_code == 201
    assert response.json()["role"] == "CITIZEN"
    assert response.json()["email"] == "asha@example.com"
    assert "password" not in response.text
    with client.app.state.session_factory() as db:
        assert db.get(User, response.json()["id"]).password_hash.startswith("$argon2id$")


def test_role_cannot_be_chosen(client):
    assert client.post("/api/v1/auth/register", json={**REG, "role": "ADMIN"}).status_code == 422


def test_duplicate_email_rejected(client):
    client.post("/api/v1/auth/register", json=REG)
    again = client.post("/api/v1/auth/register", json={**REG, "email": "ASHA@example.com"})
    assert again.status_code == 409


def test_validation_errors_do_not_echo_password(client):
    response = client.post("/api/v1/auth/register", json={**REG, "password": "Zq7!x"})
    assert response.status_code == 422
    assert "Zq7!x" not in response.text


def test_login_and_me(client, make_user):
    _, headers = make_user("a@example.com")
    assert client.get(ME, headers=headers).json()["email"] == "a@example.com"


@pytest.mark.parametrize("email", ["a@example.com", "nobody@example.com"])
def test_invalid_login_is_generic(client, make_user, email):
    make_user("a@example.com")
    response = client.post("/api/v1/auth/login", json={"email": email, "password": "wrong-pass"})
    assert response.status_code == 401
    assert response.json() == {"detail": "Invalid email or password"}


def test_missing_invalid_and_expired_tokens_rejected(client, make_user, settings):
    user_id, _ = make_user("a@example.com")
    past = datetime.now(timezone.utc) - timedelta(minutes=1)
    expired = jwt.encode(
        {"sub": user_id, "exp": past, "iat": past, "type": "access"},
        settings.jwt_secret.get_secret_value(),
        algorithm="HS256",
    )
    forged = jwt.encode({"sub": user_id, "type": "access"}, "x" * 40, algorithm="HS256")
    assert client.get(ME).status_code == 401
    for token in ("garbage", expired, forged):
        assert client.get(ME, headers={"Authorization": f"Bearer {token}"}).status_code == 401


def test_inactive_user_rejected(client, make_user):
    user_id, headers = make_user("a@example.com")
    with client.app.state.session_factory() as db:
        db.get(User, user_id).is_active = False
        db.commit()
    assert client.get(ME, headers=headers).status_code == 403
    login = client.post("/api/v1/auth/login", json={"email": "a@example.com", "password": PASSWORD})
    assert login.status_code == 401


def test_app_refuses_to_start_without_secret(settings):
    from app.main import create_app

    with pytest.raises(RuntimeError):
        create_app(settings.model_copy(update={"jwt_secret": None}))
