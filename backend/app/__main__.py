import uvicorn

from app.core.config import Settings

settings = Settings()
uvicorn.run("app.main:create_app", factory=True, host=settings.host, port=settings.port)
