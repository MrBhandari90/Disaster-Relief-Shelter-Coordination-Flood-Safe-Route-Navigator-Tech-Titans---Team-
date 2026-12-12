from pathlib import Path

from sqlalchemy import Engine, text

from app import models  # noqa: F401  (registers models on Base)
from app.db.base import Base


def init_db(engine: Engine) -> None:
    Path(engine.url.database).parent.mkdir(parents=True, exist_ok=True)
    Base.metadata.create_all(engine)
    with engine.connect() as connection:
        connection.execute(text("SELECT 1"))
