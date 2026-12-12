import pytest
from fastapi.testclient import TestClient

from app.core.config import Settings
from app.main import create_app
from app.models import Role, User


@pytest.fixture
def db_path(tmp_path):
    return tmp_path / "data" / "test.db"


@pytest.fixture
def settings(db_path):
    return Settings(
        _env_file=None,
        app_name="ResQ API",
        api_version="0.1.0",
        debug=False,
        database_url=f"sqlite:///{db_path.as_posix()}",
        cors_origins=["http://localhost:5173"],
        jwt_secret="test-only-secret-0123456789abcdef0123456789",
    )


@pytest.fixture
def client(settings):
    with TestClient(create_app(settings), raise_server_exceptions=False) as test_client:
        yield test_client


PASSWORD = "Str0ng-pass-123"


@pytest.fixture
def make_user(client):
    def make(email, role="CITIZEN"):
        body = {"full_name": "Test User", "email": email, "password": PASSWORD}
        user = client.post("/api/v1/auth/register", json=body).json()
        with client.app.state.session_factory() as db:
            db.get(User, user["id"]).role = Role(role)
            db.commit()
        login = client.post("/api/v1/auth/login", json={"email": email, "password": PASSWORD})
        return user["id"], {"Authorization": f"Bearer {login.json()['access_token']}"}

    return make


@pytest.fixture
def admin(make_user):
    return make_user("admin@example.com", "ADMIN")[1]


@pytest.fixture
def make_shelter(client, admin):
    def make(name="Test Shelter", **extra):
        body = {"name": name, "address": "Test address", "latitude": 0, "longitude": 0, **extra}
        response = client.post("/api/v1/shelters", json=body, headers=admin)
        assert response.status_code == 201, response.text
        return response.json()

    return make
