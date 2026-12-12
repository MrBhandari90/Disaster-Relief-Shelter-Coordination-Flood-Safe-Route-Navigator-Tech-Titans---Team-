"""Server-side Firebase Cloud Messaging (FCM) delivery wrapper."""
from dataclasses import dataclass
import logging
import os
from pathlib import Path

import firebase_admin
from firebase_admin import credentials, messaging

logger = logging.getLogger(__name__)


@dataclass
class PushResult:
    ok: bool
    message_id: str | None = None
    permanent_invalid_token: bool = False
    error: str | None = None


class PushService:
    is_configured: bool = False

    def send_data(self, token: str, data: dict[str, str], priority: str = "high") -> PushResult:
        raise NotImplementedError


class FirebasePushService(PushService):
    def __init__(self, credentials_path: Path | None = None):
        self._credentials_path = credentials_path
        self._app = None
        self._init_error: str | None = None
        self._try_init()

    def _try_init(self) -> None:
        path = self._credentials_path
        if path is None:
            env_path = os.getenv("GOOGLE_APPLICATION_CREDENTIALS")
            if env_path:
                path = Path(env_path)
        if path is None or not path.is_file():
            self.is_configured = False
            self._init_error = "Firebase Admin credentials not configured on server"
            return
        try:
            name = f"resq-{path.resolve()}"
            try:
                self._app = firebase_admin.get_app(name)
            except ValueError:
                cred = credentials.Certificate(str(path))
                self._app = firebase_admin.initialize_app(cred, name=name)
            self.is_configured = True
            self._init_error = None
        except Exception as exc:
            logger.exception("Failed to initialize Firebase Admin SDK")
            self.is_configured = False
            self._init_error = f"Firebase Admin init failed: {type(exc).__name__}"

    def send_data(self, token: str, data: dict[str, str], priority: str = "high") -> PushResult:
        if not self.is_configured or self._app is None:
            return PushResult(
                ok=False,
                permanent_invalid_token=False,
                error=self._init_error or "Firebase Admin credentials not configured",
            )
        try:
            msg = messaging.Message(
                token=token,
                data={k: str(v) for k, v in data.items()},
                android=messaging.AndroidConfig(priority=priority),
            )
            message_id = messaging.send(msg, app=self._app)
            return PushResult(ok=True, message_id=message_id)
        except messaging.UnregisteredError:
            return PushResult(
                ok=False,
                permanent_invalid_token=True,
                error="Device registration token expired or unregistered",
            )
        except firebase_admin.exceptions.InvalidArgumentError as exc:
            msg = str(exc)
            invalid = "registration token" in msg.lower() or "invalid argument" in msg.lower()
            return PushResult(ok=False, permanent_invalid_token=invalid, error="Invalid push token")
        except Exception as exc:
            logger.warning("FCM push failed: %s", type(exc).__name__)
            return PushResult(ok=False, permanent_invalid_token=False, error=f"Push send error: {type(exc).__name__}")

