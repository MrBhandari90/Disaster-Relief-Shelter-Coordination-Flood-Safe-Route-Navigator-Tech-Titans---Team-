class RouteError(Exception):
    """A route cannot be returned. The message is safe to show to clients."""

    def __init__(self, code: str, message: str, status: int = 422):
        super().__init__(message)
        self.code, self.message, self.status = code, message, status
