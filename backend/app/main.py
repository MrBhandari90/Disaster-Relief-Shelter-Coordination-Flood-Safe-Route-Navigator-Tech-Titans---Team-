import asyncio
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.encoders import jsonable_encoder
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

from app.api.routes import auth, community, hazards, health, map_layers, routing, shelters, sos
from app.core.config import Settings
from app.db.init_db import init_db
from app.db.session import build_engine, build_session_factory
from app.models import now
from app.routing.errors import RouteError
from app.routing.graph import GraphManager
from app.routing.db_hazards import DatabaseHazardProvider
from app.routing.hazards import HazardProvider
from app.routing.service import RouteService
from app.services.hazard_events import HazardEventHub
from app.services.push import FirebasePushService

MAX_ROUTE_BODY_BYTES = 1024
MAX_HAZARD_BODY_BYTES = 8192  # a 1000-character description can take 4 bytes per character

logger = logging.getLogger(__name__)


def create_app(settings: Settings | None = None,
               hazard_provider: HazardProvider | None = None) -> FastAPI:
    settings = settings or Settings()
    if settings.jwt_secret is None:
        raise RuntimeError("Set RESQ_JWT_SECRET (see backend/README.md)")
    engine = build_engine(settings.database_url)
    hazard_hub = HazardEventHub()

    @asynccontextmanager
    async def lifespan(_app: FastAPI):
        init_db(engine)
        hazard_hub.bind_loop(asyncio.get_running_loop())
        yield
        engine.dispose()

    # FastAPI's own debug flag stays off so tracebacks never reach clients.
    app = FastAPI(
        title=settings.app_name,
        description="Backend for ResQ, a disaster-relief and emergency-assistance app.",
        version=settings.api_version,
        lifespan=lifespan,
    )
    app.state.settings = settings
    app.state.engine = engine
    app.state.session_factory = build_session_factory(engine)
    app.state.hazard_hub = hazard_hub
    graphs = GraphManager(settings.graph_path)
    app.state.route_service = RouteService(
        settings, graphs,
        hazard_provider or DatabaseHazardProvider(app.state.session_factory, graphs, settings))
    app.state.push_service = FirebasePushService(settings.firebase_credentials_path)
    logging.getLogger("app").setLevel(logging.DEBUG if settings.debug else logging.INFO)

    @app.middleware("http")
    async def limit_route_requests(request: Request, call_next):
        if request.method == "POST" and request.url.path.startswith(
                ("/api/v1/routes/", "/api/v1/hazards", "/api/v1/sos")):
            length = request.headers.get("content-length", "")
            if not length.isdigit():
                return JSONResponse({"detail": "Content-Length required"}, status_code=411)
            hazard = not request.url.path.startswith("/api/v1/routes/")
            if int(length) > (MAX_HAZARD_BODY_BYTES if hazard else MAX_ROUTE_BODY_BYTES):
                return JSONResponse({"detail": "Request too large"}, status_code=413)
        response = await call_next(request)
        response.headers["X-ResQ-Server-Date"] = str(int(now().timestamp() * 1000))
        return response

    app.add_middleware(
        CORSMiddleware,
        allow_origins=settings.cors_origins,
        allow_methods=["*"],
        allow_headers=["*"],
    )

    @app.exception_handler(RouteError)
    async def route_error(_: Request, error: RouteError) -> JSONResponse:
        return JSONResponse({"detail": error.message, "code": error.code},
                            status_code=error.status)

    @app.exception_handler(Exception)
    async def unhandled_error(request: Request, error: Exception) -> JSONResponse:
        logger.error("Unhandled error on %s", request.url.path, exc_info=error)
        return JSONResponse({"detail": "Internal server error"}, status_code=500)

    @app.exception_handler(RequestValidationError)
    async def invalid_request(_: Request, error: RequestValidationError) -> JSONResponse:
        # Omit "input" and "ctx" so passwords are never echoed back.
        detail = [{k: e[k] for k in ("loc", "msg", "type")} for e in error.errors()]
        return JSONResponse({"detail": jsonable_encoder(detail)}, status_code=422)

    @app.get("/", tags=["root"])
    def root() -> dict[str, str]:
        return {"message": "Welcome to the ResQ API", "version": settings.api_version}

    app.include_router(health.router)
    for module in (health, auth, shelters, hazards, sos, routing, community, map_layers):
        app.include_router(module.router, prefix="/api/v1")
    return app

