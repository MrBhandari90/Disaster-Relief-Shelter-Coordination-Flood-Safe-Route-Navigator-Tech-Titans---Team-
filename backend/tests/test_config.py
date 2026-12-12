import pytest
from pydantic import ValidationError

from app.core.config import BACKEND_DIR, Settings


@pytest.mark.parametrize(
    "bad",
    [{"port": 0}, {"database_url": "not-a-url"}, {"cors_origins": ["example.com"]}],
)
def test_invalid_values_are_rejected(bad):
    with pytest.raises(ValidationError):
        Settings(_env_file=None, **bad)


def test_relative_database_path_is_anchored_to_backend():
    settings = Settings(_env_file=None, database_url="sqlite:///./data/x.db")
    assert settings.database_url == f"sqlite:///{(BACKEND_DIR / 'data/x.db').as_posix()}"


def test_environment_variables_are_read(monkeypatch):
    monkeypatch.setenv("RESQ_PORT", "9001")
    assert Settings(_env_file=None).port == 9001
