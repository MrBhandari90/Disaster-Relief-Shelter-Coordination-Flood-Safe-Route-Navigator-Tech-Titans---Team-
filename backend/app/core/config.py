from pathlib import Path

from pydantic import Field, SecretStr, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict
from sqlalchemy.engine import make_url
from sqlalchemy.exc import ArgumentError

BACKEND_DIR = Path(__file__).resolve().parents[2]


class Settings(BaseSettings):
    """Read from RESQ_* environment variables, then backend/.env."""

    model_config = SettingsConfigDict(
        env_prefix="RESQ_", env_file=BACKEND_DIR / ".env", extra="ignore"
    )

    app_name: str = Field("ResQ API", min_length=1)
    api_version: str = Field("0.1.0", min_length=1)
    debug: bool = False
    database_url: str = f"sqlite:///{(BACKEND_DIR / 'data' / 'resq.db').as_posix()}"
    cors_origins: list[str] = ["http://localhost:5173", "http://localhost:3000"]
    jwt_secret: SecretStr | None = None
    access_token_minutes: int = Field(60, ge=1, le=1440)
    host: str = "127.0.0.1"
    port: int = Field(8000, ge=1, le=65535)
    graph_path: Path = BACKEND_DIR / "data" / "graph" / "roads.graphml"
    max_snap_metres: float = Field(300, gt=0, le=2000)
    hazard_factor_low: float = Field(1.5, ge=1, le=100)
    hazard_factor_moderate: float = Field(3.0, ge=1, le=100)
    # Hazard reports (Part 6)
    hazard_match_radius_m: float = Field(30, gt=0, le=500)  # report -> road segment
    hazard_ambiguity_margin_m: float = Field(10, ge=0, le=100)
    hazard_verified_ttl_hours: int = Field(24, ge=1, le=720)  # verified reports expire after this
    hazard_rate_limit_count: int = Field(5, ge=1, le=1000)
    hazard_rate_limit_window_s: int = Field(3600, ge=1, le=86400)
    hazard_show_pending: bool = True  # pending reports visible (as unconfirmed) to signed-in users
    # Community Nearby Emergency Response
    nearby_radius_km: float = Field(2.0, gt=0, le=50.0)
    nearby_location_freshness_s: int = Field(300, ge=30, le=3600)
    nearby_max_accuracy_m: float = Field(500.0, gt=0, le=5000.0)
    nearby_max_notifications_per_sos: int = Field(15, ge=1, le=200)
    nearby_rate_limit_count: int = Field(3, ge=1, le=50)
    nearby_rate_limit_window_s: int = Field(900, ge=60, le=86400)
    nearby_max_responders_per_sos: int = Field(5, ge=1, le=50)
    nearby_event_ttl_hours: int = Field(6, ge=1, le=72)
    sos_create_rate_limit_count: int = Field(25, ge=1, le=200)
    sos_create_rate_limit_window_s: int = Field(3600, ge=60, le=86400)
    firebase_credentials_path: Path | None = None

    @field_validator("firebase_credentials_path")
    @classmethod
    def resolve_firebase_path(cls, value: Path | None) -> Path | None:
        if value is None:
            return None
        return value if value.is_absolute() else BACKEND_DIR / value

    @field_validator("graph_path")
    @classmethod
    def resolve_graph_path(cls, value: Path) -> Path:
        return value if value.is_absolute() else BACKEND_DIR / value

    @field_validator("database_url")
    @classmethod
    def check_database_url(cls, value: str) -> str:
        try:
            url = make_url(value)
        except ArgumentError as error:
            raise ValueError("database_url is not a valid database URL") from error
        if url.get_backend_name() != "sqlite" or url.database in (None, "", ":memory:"):
            raise ValueError("database_url must point to a SQLite file")
        path = Path(url.database)
        if not path.is_absolute():
            path = BACKEND_DIR / path
        return f"sqlite:///{path.as_posix()}"

    @field_validator("jwt_secret")
    @classmethod
    def check_secret(cls, value: SecretStr | None) -> SecretStr | None:
        if value is not None and not value.get_secret_value():
            return None
        if value is not None and len(value.get_secret_value()) < 32:
            raise ValueError("jwt_secret must be at least 32 characters")
        return value

    @field_validator("cors_origins")
    @classmethod
    def check_origins(cls, origins: list[str]) -> list[str]:
        for origin in origins:
            if origin != "*" and not origin.startswith(("http://", "https://")):
                raise ValueError("each CORS origin must be '*' or start with http(s)://")
        return origins
