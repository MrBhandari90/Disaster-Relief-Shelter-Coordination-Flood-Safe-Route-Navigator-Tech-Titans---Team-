import shutil

from sqlalchemy import text


def test_root_identifies_api(client):
    response = client.get("/")
    assert response.status_code == 200
    assert response.json() == {"message": "Welcome to the ResQ API", "version": "0.1.0"}


def test_health_reports_connected_database(client):
    for path in ("/health", "/api/v1/health"):
        response = client.get(path)
        assert response.status_code == 200
        assert response.json() == {
            "status": "ok",
            "application": "ResQ API",
            "version": "0.1.0",
            "database": "connected",
        }


def test_health_detects_unreachable_database(client, db_path):
    client.app.state.engine.dispose()
    shutil.rmtree(db_path.parent)
    db_path.parent.write_text("a file where the directory should be")
    response = client.get("/api/v1/health")
    assert response.status_code == 503
    assert response.json()["database"] == "disconnected"
    assert str(db_path) not in response.text


def test_startup_initializes_database(client, db_path):
    assert db_path.is_file()
    with client.app.state.session_factory() as session:
        assert session.execute(text("PRAGMA foreign_keys")).scalar_one() == 1


def test_docs_are_served(client):
    for path in ("/docs", "/redoc", "/openapi.json"):
        assert client.get(path).status_code == 200, path


def test_cors_allows_only_configured_origins(client):
    allowed = client.get("/", headers={"Origin": "http://localhost:5173"})
    denied = client.get("/", headers={"Origin": "http://evil.example"})
    assert allowed.headers["access-control-allow-origin"] == "http://localhost:5173"
    assert "access-control-allow-origin" not in denied.headers


def test_unhandled_errors_hide_details(client):
    def boom():
        raise RuntimeError("secret detail")

    client.app.add_api_route("/boom", boom)
    response = client.get("/boom")
    assert response.status_code == 500
    assert response.json() == {"detail": "Internal server error"}
