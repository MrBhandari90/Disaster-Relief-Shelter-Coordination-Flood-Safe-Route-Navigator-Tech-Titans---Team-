from pathlib import Path

from sqlalchemy import Engine, text

from app import models  # noqa: F401  (registers models on Base)
from app.db.base import Base


def init_db(engine: Engine) -> None:
    Path(engine.url.database).parent.mkdir(parents=True, exist_ok=True)
    Base.metadata.create_all(engine)
    with engine.begin() as connection:
        cols = {row[1] for row in connection.execute(text("PRAGMA table_info(sos_alerts)"))}
        if cols:
            if "sender_name" not in cols:
                connection.execute(text("ALTER TABLE sos_alerts ADD COLUMN sender_name VARCHAR(100)"))
            if "location_is_last_known" not in cols:
                connection.execute(text("ALTER TABLE sos_alerts ADD COLUMN location_is_last_known BOOLEAN NOT NULL DEFAULT 0"))
            if "client_created_at" not in cols:
                connection.execute(text("ALTER TABLE sos_alerts ADD COLUMN client_created_at DATETIME"))
        connection.execute(text("SELECT 1"))
